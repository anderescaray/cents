package io.github.anderescaray.cents.shared

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Account
import io.github.anderescaray.cents.domain.model.Category
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.domain.model.takesIncomeAndExpenses
import io.github.anderescaray.cents.domain.repository.AccountRepository
import io.github.anderescaray.cents.domain.repository.CategoryRepository
import io.github.anderescaray.cents.domain.repository.EntryDefaultsRepository
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.sharedsync.InvalidCode
import io.github.anderescaray.cents.sharedsync.SyncRefused
import io.github.anderescaray.cents.ui.filter.TransactionFilterStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/** How often an open screen asks for news. A free project counts every byte of it. */
private const val POLL_INTERVAL = 45_000L

/** How long a deletion can be taken back. */
private const val UNDO_WINDOW = 6_000L

@HiltViewModel
class SharedViewModel
    @Inject
    constructor(
        private val store: SharedStore,
        private val ledger: SharedLedger,
        private val rounds: SharedRefresh,
        internal val family: FamilySharing,
        accountRepository: AccountRepository,
        categoryRepository: CategoryRepository,
        private val filters: TransactionFilterStore = TransactionFilterStore(),
        entryDefaults: EntryDefaultsRepository = EntryDefaultsRepository.None,
    ) : ViewModel() {
        val configured get() = store.configured
        val error = MutableStateFlow<Int?>(null)
        val book: StateFlow<SharedBook?> =
            store.data
                .catch { error.value = R.string.sh_error }
                .stateIn(viewModelScope, SharingStarted.Lazily, null)

        /** The accounts and categories of the owner's that a payment can be recorded under. */
        val accounts: StateFlow<List<Account>> =
            accountRepository
                .observeAccounts()
                .map { all -> all.filter { it.takesIncomeAndExpenses && it.currency == "EUR" } }
                .held()

        /** The account of the owner's that what they pay starts on: the last one used, or the first. */
        internal val usualAccount: StateFlow<Long?> =
            combine(accounts, entryDefaults.observeLastAccountId()) { all, last ->
                (all.find { it.id == last } ?: all.firstOrNull())?.id
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(UNDO_WINDOW), null)
        val categories: StateFlow<List<Category>> =
            categoryRepository
                .observeAllCategories()
                .map { all -> all.filter { it.kind == CategoryKind.EXPENSE && !it.archived } }
                .held()
        val links: StateFlow<Map<String, Long>> =
            ledger.links.stateIn(viewModelScope, SharingStarted.WhileSubscribed(UNDO_WINDOW), emptyMap())

        /** The spaces that could not be reached last time. */
        val unreachable = MutableStateFlow<Set<String>>(emptySet())
        val busy = MutableStateFlow(false)

        /** What was just deleted, while it can still be brought back. */
        val erased = MutableStateFlow<Erased?>(null)

        /** The payment just recorded, while it can still be taken back. */
        val recorded = MutableStateFlow<Recorded?>(null)

        /** True while something confirmed is being written. A confirming button waits for it. */
        val saving = MutableStateFlow(false)

        private fun <T> Flow<List<T>>.held() =
            stateIn(viewModelScope, SharingStarted.WhileSubscribed(UNDO_WINDOW), emptyList())

        /** Whether there is a group to ask about when [spaceId] goes. */
        internal suspend fun hasGroup(spaceId: String): Boolean = store.hasGroup(spaceId)

        /** A list still narrowed to a group that went would read as empty, with nothing to say why. */
        internal fun forgetGroup(id: Long) {
            if (filters.filter.value.groupId == id) filters.apply(filters.filter.value.copy(groupId = null))
        }

        /**
         * For what the owner waits for: one at a time, and [done] only once it worked. False when
         * something else was still going on and this was not even started.
         */
        fun perform(
            done: (String) -> Unit = {},
            action: suspend SharedStore.() -> String,
        ): Boolean {
            if (busy.value) return false
            busy.value = true
            viewModelScope.launch {
                attempt { done(store.action()) }
                busy.value = false
            }
            return true
        }

        fun change(
            space: Space,
            transform: (Space) -> Space,
        ) {
            viewModelScope.launch { attempt { store.update(space.id) { transform(it) } } }
        }

        fun record(action: suspend SharedLedger.() -> Unit) {
            viewModelScope.launch { attempt { ledger.action() } }
        }

        /**
         * Writes what the owner just confirmed. One at a time, so that a double tap is one write, and
         * [done], which is what closes the form, only once it is on this phone. A failure leaves the
         * form as it was and says why.
         */
        fun submit(
            done: () -> Unit = {},
            action: suspend SharedLedger.() -> Unit,
        ) = confirm(done) { ledger.action() }

        /** [submit] for a payment, which can be taken back whole for a moment. */
        fun settle(
            done: () -> Unit = {},
            action: suspend SharedLedger.() -> Recorded,
        ) = confirm(done) {
            val payment = ledger.action()
            recorded.value = payment
            viewModelScope.launch {
                delay(UNDO_WINDOW)
                recorded.compareAndSet(payment, null)
            }
        }

        private fun confirm(
            done: () -> Unit,
            action: suspend () -> Unit,
        ) {
            if (saving.value) return
            saving.value = true
            viewModelScope.launch {
                try {
                    if (attempt(action)) done()
                } finally {
                    saving.value = false
                }
            }
        }

        fun undoRecorded() {
            val payment = recorded.value ?: return
            recorded.value = null
            record { undo(payment) }
        }

        /** A new charge, or the rule for one that comes round. Written once, however often it is asked. */
        internal fun save(
            space: Space,
            draft: ExpenseDraft,
            done: () -> Unit,
        ) = confirm(done) {
            val expense = draft.expense
            if (draft.remember != null) {
                store.configure {
                    val others = it.participants - space.id
                    it.copy(participants = if (draft.remember) others + (space.id to expense.shares.keys) else others)
                }
            }
            val known = store.load().spaces.getValue(space.id)
            when {
                expense.id in known.recordNames || expense.id in known.rules -> Unit
                draft.repeats != null -> repeat(space.id, expense, draft.repeats, draft.joint)
                draft.joint != null -> ledger.spendJointly(space.id, expense.from(draft.joint))
                else -> ledger.pay(space.id, expense, draft.booking)
            }
        }

        /** The same purchase, as something the joint account [account] paid. */
        private fun SharedExpense.from(account: String) =
            HouseEntry(HouseKind.EXPENSE, account, cents, date, title, category = category, id = id, by = by)

        private suspend fun repeat(
            spaceId: String,
            expense: SharedExpense,
            frequency: Frequency,
            joint: String?,
        ) {
            store.update(spaceId) { current ->
                if (joint != null) current.holding(joint)
                val (filed, category) = current.withCategory(expense.category)
                val rule =
                    SharedRule(
                        id = expense.id,
                        title = expense.title,
                        cents = expense.cents,
                        payer = if (joint == null) expense.payer else "",
                        shares = if (joint == null) expense.shares else emptyMap(),
                        frequency = frequency,
                        start = expense.date,
                        category = category,
                        accountId = joint.orEmpty(),
                    )
                filed.copy(rules = filed.rules + (rule.id to rule))
            }
            store.generate()
        }

        /** What this phone alone remembers: the order of the list, what was dismissed. */
        fun configure(change: (BookSettings) -> BookSettings) {
            viewModelScope.launch { attempt { store.configure(change) } }
        }

        /** Asks the service again for one space, because the owner tapped its sync state. */
        fun retry(space: Space) =
            perform {
                try {
                    refresh(space.id)
                    unreachable.update { it - space.id }
                } catch (offline: IOException) {
                    unreachable.update { it + space.id }
                    throw offline
                }
                space.id
            }

        internal suspend fun alike(
            cents: Long,
            paying: Boolean,
            date: java.time.LocalDate,
        ) = if (cents > 0) ledger.alike(cents, paying, date) else emptyList()

        fun erase(
            space: Space,
            record: String,
        ) = erasing { erase(space.id, record) }

        /** [erase] for a joint account and everything on it. */
        internal fun eraseAccount(
            space: Space,
            accountId: String,
        ) = erasing { eraseAccount(space.id, accountId) }

        private fun erasing(action: suspend SharedLedger.() -> Erased) {
            viewModelScope.launch {
                attempt {
                    val gone = ledger.action()
                    erased.value = gone
                    launch {
                        delay(UNDO_WINDOW)
                        erased.compareAndSet(gone, null)
                    }
                }
            }
        }

        fun undo() {
            val gone = erased.value ?: return
            erased.value = null
            record { restore(gone) }
        }

        internal fun withFamily(action: suspend FamilySharing.() -> Unit) = perform { family.action().let { "" } }

        /** True when it worked. What went wrong is said in [error]. */
        private suspend fun attempt(action: suspend () -> Unit): Boolean {
            try {
                action()
                return true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Stale) {
                error.value = R.string.sh_core_changed
            } catch (_: StillSettled) {
                error.value = R.string.sh_core_still_settled
            } catch (_: InvalidCode) {
                error.value = R.string.sh_error_code
            } catch (refused: SyncRefused) {
                error.value =
                    when {
                        refused.limited -> R.string.sh_error_limited
                        refused.denied -> R.string.sh_error_denied
                        else -> R.string.sh_error
                    }
            } catch (_: IOException) {
                error.value = R.string.sh_error
            } catch (
                @Suppress("TooGenericExceptionCaught") _: RuntimeException,
            ) {
                error.value = R.string.sh_error_action
            }
            return false
        }

        /** Keeps an open screen current. What arrives this way is on screen, so nothing announces it. */
        suspend fun poll() {
            while (true) {
                try {
                    unreachable.value = rounds.all().failed
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (
                    @Suppress("TooGenericExceptionCaught") _: Exception,
                ) {
                    error.value = R.string.sh_error_action
                }
                delay(POLL_INTERVAL)
            }
        }
    }
