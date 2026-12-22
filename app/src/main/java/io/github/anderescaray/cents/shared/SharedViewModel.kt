package io.github.anderescaray.cents.shared

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Account
import io.github.anderescaray.cents.domain.model.Category
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.takesIncomeAndExpenses
import io.github.anderescaray.cents.domain.repository.AccountRepository
import io.github.anderescaray.cents.domain.repository.CategoryRepository
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.InvalidCode
import io.github.anderescaray.cents.sharedsync.SyncRefused
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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

        private fun <T> Flow<List<T>>.held() =
            stateIn(viewModelScope, SharingStarted.WhileSubscribed(UNDO_WINDOW), emptyList())

        /** For what the owner waits for: one at a time, and [done] only once it worked. */
        fun perform(
            done: (String) -> Unit = {},
            action: suspend SharedStore.() -> String,
        ) {
            if (busy.value) return
            busy.value = true
            viewModelScope.launch {
                attempt { done(store.action()) }
                busy.value = false
            }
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

        internal suspend fun alike(
            cents: Long,
            paying: Boolean,
            date: java.time.LocalDate,
        ) = if (cents > 0) ledger.alike(cents, paying, date) else emptyList()

        fun erase(
            space: Space,
            record: String,
        ) {
            viewModelScope.launch {
                attempt {
                    val gone = ledger.erase(space.id, record)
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

        private suspend fun attempt(action: suspend () -> Unit) {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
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
