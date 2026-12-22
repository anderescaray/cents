package io.github.anderescaray.cents.ui.feature.capture

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.domain.model.Account
import io.github.anderescaray.cents.domain.model.CaptureSource
import io.github.anderescaray.cents.domain.model.JointTarget
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.model.takesIncomeAndExpenses
import io.github.anderescaray.cents.domain.repository.AccountRepository
import io.github.anderescaray.cents.domain.repository.CaptureSettingsRepository
import io.github.anderescaray.cents.domain.repository.JointAccounts
import io.github.anderescaray.cents.domain.repository.JointOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * One chosen app, and the name of the account what it announces lands in.
 *
 * [accountName] is null when that account is gone or archived: capture then keeps nothing from
 * the app (`CaptureOutcome.IgnoreReason.NO_ACCOUNT`), and the screen has to say so rather than
 * show an app that looks set up and silently is not.
 */
@Immutable
data class CaptureSourceRow(
    val source: CaptureSource,
    val accountName: String?,
    /** How many words make this app's notification an expense, and an income. */
    val expenseWordCount: Int = 0,
    val incomeWordCount: Int = 0,
    /**
     * Its account is one an app may be tied to. False for one already in a broker (D32), which it
     * keeps, shown as current, though a broker is not offered to move to.
     */
    val accountOffered: Boolean = true,
)

@Immutable
data class CaptureUiState(
    val enabled: Boolean = false,
    val notifyOnCapture: Boolean = false,
    val sources: List<CaptureSourceRow> = emptyList(),
    /** The accounts an app can be tied to: the active ones that are not brokers (D32). */
    val accounts: List<Account> = emptyList(),
    val joint: List<JointOption> = emptyList(),
    val expenseWordCount: Int = 0,
    val incomeWordCount: Int = 0,
    /** How many words rule an amount out, for every app. */
    val ignoreWordCount: Int = 0,
    /** The app whose account is being changed, while that sheet is open. */
    val editing: CaptureSourceRow? = null,
    /** The app waiting on "stop reading it?", while that alert is open. */
    val stopping: CaptureSourceRow? = null,
    val isLoading: Boolean = true,
) {
    /** An app needs an account to write to, so with none there is nothing to choose one for. */
    val canAddApp: Boolean get() = accounts.isNotEmpty() || joint.isNotEmpty()
}

/**
 * Settings › Capture (PRD §4.6, `DECISIONS.md` D29): the switch, the apps it reads and where each
 * one's movements go, and how many words each list holds.
 *
 * Whether the system has granted *Notification access* is not here: it can change behind the
 * app's back in system settings, so the screen asks the phone each time it comes back into view.
 */
@HiltViewModel
class CaptureViewModel
    @Inject
    constructor(
        private val settings: CaptureSettingsRepository,
        accounts: AccountRepository,
        joint: JointAccounts = JointAccounts.None,
    ) : ViewModel() {
        private val editingPackage = MutableStateFlow<String?>(null)
        private val stoppingPackage = MutableStateFlow<String?>(null)

        val uiState: StateFlow<CaptureUiState> =
            combine(
                settings.observe(),
                accounts.observeAccounts(),
                editingPackage,
                stoppingPackage,
                joint.observe(),
            ) { setup, active, editing, stopping, shared ->
                val names = active.associate { it.id to it.name }
                val offered = active.filter { it.takesIncomeAndExpenses }
                val rows =
                    setup.sources.map {
                        CaptureSourceRow(
                            source = it,
                            accountName =
                                if (it.joint == null) {
                                    names[it.accountId]
                                } else {
                                    shared.find { option -> option.target == it.joint }?.name
                                },
                            accountOffered = it.joint != null || offered.any { account -> account.id == it.accountId },
                            expenseWordCount = setup.wordsFor(it.packageName, TransactionKind.EXPENSE).size,
                            incomeWordCount = setup.wordsFor(it.packageName, TransactionKind.INCOME).size,
                        )
                    }
                CaptureUiState(
                    enabled = setup.enabled,
                    notifyOnCapture = setup.notifyOnCapture,
                    sources = rows,
                    accounts = offered,
                    joint = shared,
                    expenseWordCount = setup.expenseWords.size,
                    ignoreWordCount = setup.ignoreWords.size,
                    incomeWordCount = setup.incomeWords.size,
                    editing = rows.firstOrNull { it.source.packageName == editing },
                    stopping = rows.firstOrNull { it.source.packageName == stopping },
                    isLoading = false,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = CaptureUiState(),
            )

        fun setEnabled(enabled: Boolean) {
            viewModelScope.launch { settings.setEnabled(enabled) }
        }

        fun setNotifyOnCapture(enabled: Boolean) {
            viewModelScope.launch { settings.setNotifyOnCapture(enabled) }
        }

        fun edit(packageName: String) {
            editingPackage.value = packageName
        }

        fun closeEditor() {
            editingPackage.value = null
        }

        /** Sends what the app being edited announces to [accountId] from now on. */
        fun moveTo(
            accountId: Long,
            joint: JointTarget? = null,
        ) {
            val source = uiState.value.editing?.source ?: return
            editingPackage.value = null
            viewModelScope.launch { settings.putSource(source.copy(accountId = accountId, joint = joint)) }
        }

        /** Asks before the app being edited stops being read: the sheet closes, the alert opens. */
        fun requestStop() {
            stoppingPackage.value = editingPackage.value ?: return
            editingPackage.value = null
        }

        fun cancelStop() {
            stoppingPackage.value = null
        }

        /** Stops reading the app. What it already recorded stays in the list. */
        fun confirmStop() {
            val packageName = stoppingPackage.value ?: return
            stoppingPackage.value = null
            viewModelScope.launch { settings.removeSource(packageName) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }
