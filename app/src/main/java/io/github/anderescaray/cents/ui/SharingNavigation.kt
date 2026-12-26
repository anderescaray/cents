package io.github.anderescaray.cents.ui

import android.content.Context
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.shared.SharedRequest
import io.github.anderescaray.cents.shared.SharedScreen
import io.github.anderescaray.cents.shared.SharedStore
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.WithShared
import io.github.anderescaray.cents.shared.joint
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSwitch
import io.github.anderescaray.cents.ui.components.CentsTabItem
import io.github.anderescaray.cents.ui.components.displayMoney
import io.github.anderescaray.cents.ui.feature.filters.TransactionFiltersScreen
import io.github.anderescaray.cents.ui.feature.transactions.TransactionsScreen
import io.github.anderescaray.cents.ui.navigation.Destination
import io.github.anderescaray.cents.ui.navigation.activeTabs
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

private val Context.sharingPreferences by preferencesDataStore("sharingNavigation")
private val showTab = booleanPreferencesKey("sharedTab")

internal data class SharingNavigation(
    val available: Boolean = false,
    val visible: Boolean = false,
    val movedNotice: Boolean = false,
    val open: () -> Unit = {},
    val activate: () -> Unit = {},
    val dismissMovedNotice: () -> Unit = {},
    val toggle: () -> Unit = {},
    /** Where Shared should open next, set from anywhere and cleared once it has. */
    val request: SharedRequest? = null,
    val ask: (SharedRequest?) -> Unit = {},
    /** The owner's own new movement, which the capsule's add button always leads to in the end. */
    val newMovement: () -> Unit = {},
) {
    fun openSpace(id: String) {
        ask(SharedRequest(space = id))
        open()
    }

    /** What the capsule's add button does: on Shared it adds there, everywhere else a movement. */
    fun add(onShared: Boolean) = if (onShared) ask(SharedRequest(add = true)) else newMovement()

    fun addLabel(onShared: Boolean) = if (onShared) R.string.sh_core_add else R.string.action_add_movement
}

internal val LocalSharingNavigation = compositionLocalOf { SharingNavigation() }

@Composable
internal fun rememberSharingNavigation(navController: NavHostController): SharingNavigation {
    val preferences = LocalContext.current.applicationContext.sharingPreferences
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf<SharedRequest?>(null) }
    var movedNotice by rememberSaveable { mutableStateOf(false) }
    val enabled by remember(
        preferences,
    ) { preferences.data.map { it[showTab] == true } }.collectAsStateWithLifecycle(false)
    return SharingNavigation(
        available = true,
        visible = enabled,
        movedNotice = movedNotice,
        open = {
            if (enabled) {
                navController.switchToTab(Destination.Shared)
            } else {
                navController.navigate(Destination.Shared) { launchSingleTop = true }
            }
        },
        activate = {
            scope.launch {
                if (preferences.activateSharedTabIfUnset()) movedNotice = true
            }
        },
        dismissMovedNotice = { movedNotice = false },
        toggle = {
            val next = !enabled
            val settingsEntry =
                navController.currentBackStack.value.lastOrNull {
                    it.destination.hasRoute(Destination.Settings::class)
                }
            if (settingsEntry != null && settingsEntry.settingsOrigin() !in activeTabs(next)) {
                navController.forgetSettingsOrigin()
            }
            scope.launch { preferences.edit { it[showTab] = next } }
        },
        request = request,
        ask = { request = it },
        newMovement = { navController.openNewMovement(TransactionKind.EXPENSE) },
    )
}

internal suspend fun DataStore<Preferences>.activateSharedTabIfUnset(): Boolean {
    var firstTime = false
    edit { prefs ->
        firstTime = prefs[showTab] == null
        if (firstTime) prefs[showTab] = true
    }
    return firstTime
}

/** One-time notice shown when creating or joining the first shared space promotes Shared to the capsule. */
@Composable
internal fun SharedTabMovedNotice(sharing: SharingNavigation) {
    if (!sharing.movedNotice) return
    CentsAlert(
        title = stringResource(R.string.sharing_moved_notice_title),
        message = stringResource(R.string.sharing_moved_notice_message),
        confirmLabel = stringResource(R.string.action_ok),
        onConfirm = sharing.dismissMovedNotice,
        onDismiss = sharing.dismissMovedNotice,
    )
}

@HiltViewModel
internal class SharedWalletModel
    @Inject
    constructor(
        store: SharedStore,
    ) : ViewModel() {
        /** What the owner owes everywhere, as Shared says it. What they are owed never hides it. */
        val owed = store.data.map { it.totals.pending.outgoing }

        val households = store.data.map { book -> book.spaces.values.filter { !it.archived && it.joint } }
    }

internal data class SharedWalletState(
    val sharedInBar: Boolean = false,
    val spaces: List<Space> = emptyList(),
    val owed: Long = 0L,
    val open: () -> Unit = {},
    val openSpace: (String) -> Unit = {},
) {
    fun hasContent(personal: Money?): Boolean {
        if (!sharedInBar) return true
        val hasJointAccounts = spaces.any { it.household.accounts.isNotEmpty() }
        val hasCombinedTotal = spaces.isNotEmpty() && personal?.currency == "EUR"
        return hasJointAccounts || hasCombinedTotal
    }
}

@Composable
internal fun rememberSharedWalletState(): SharedWalletState? {
    val nav = LocalSharingNavigation.current
    if (!nav.available) return null
    val model = hiltViewModel<SharedWalletModel>()
    val spaces by model.households.collectAsStateWithLifecycle(emptyList())
    val owed by model.owed.collectAsStateWithLifecycle(0L)
    return SharedWalletState(
        sharedInBar = nav.visible,
        spaces = spaces,
        owed = owed,
        open = nav.open,
        openSpace = nav::openSpace,
    )
}

@Composable
internal fun SharedWalletEntry(
    state: SharedWalletState,
    personal: Money?,
) {
    val spaces = state.spaces
    val jointAccounts = spaces.flatMap { space -> space.household.accounts.map { space to it } }
    val joint = Money(spaces.sumOf { it.household.balanceCents }, "EUR")
    val combinedTotal = if (spaces.isNotEmpty() && personal?.currency == "EUR") personal + joint else null
    val showTotal = combinedTotal != null
    if (state.sharedInBar && jointAccounts.isEmpty() && !showTotal) return

    CentsListSection(header = if (state.sharedInBar) stringResource(R.string.sharing_tab) else null) {
        if (!state.sharedInBar) {
            val debt =
                if (state.owed > 0) {
                    stringResource(R.string.sh_owe, displayMoney(Money(state.owed, "EUR")))
                } else {
                    null
                }
            val held = if (spaces.isEmpty()) null else stringResource(R.string.sharing_joint, displayMoney(joint))
            CentsListRow(
                title = stringResource(R.string.sharing_tab),
                onClick = state.open,
                showChevron = true,
                showSeparator = jointAccounts.isNotEmpty() || showTotal,
                subtitle = listOfNotNull(debt, held).joinToString("\n").ifBlank { null },
                modifier = Modifier.testTag(SHARED_WALLET_LINK_TAG),
            )
        }
        jointAccounts.forEachIndexed { index, (space, account) ->
            CentsListRow(
                title = account.name,
                subtitle = space.name,
                value = displayMoney(Money(space.household.balance(account.id), "EUR")),
                showChevron = true,
                showSeparator = index != jointAccounts.lastIndex || showTotal,
                onClick = { state.openSpace(space.id) },
            )
        }
        if (combinedTotal != null) {
            CentsListRow(
                title = stringResource(R.string.sharing_total, displayMoney(combinedTotal)),
                showSeparator = false,
            )
        }
    }
}

@Composable
internal fun SharedTabPreference() {
    val nav = LocalSharingNavigation.current
    if (!nav.available) return
    val label = stringResource(R.string.sharing_tab_in_bar)
    CentsListSection(header = stringResource(R.string.sharing_tab)) {
        CentsListRow(
            title = label,
            onClick = nav.toggle,
            modifier = Modifier.heightIn(min = 48.dp),
            showSeparator = false,
            trailing = {
                CentsSwitch(
                    checked = nav.visible,
                    onCheckedChange = { nav.toggle() },
                    modifier =
                        Modifier
                            .testTag(SHARED_TAB_SWITCH_TAG)
                            .semantics {
                                contentDescription = label
                                toggleableState = ToggleableState(nav.visible)
                            },
                )
            },
        )
    }
}

internal fun NavGraphBuilder.sharedRoute(navController: NavHostController) {
    composable<Destination.Shared> {
        val nav = LocalSharingNavigation.current
        SharedScreen(
            onActivated = nav.activate,
            onOpenSettings = { navController.openSettings() },
            request = nav.request,
            onRequestRead = { nav.ask(null) },
        )
    }
}

internal fun NavGraphBuilder.transactionListRoute(navController: NavHostController) {
    composable<Destination.Transactions> {
        WithShared { shared ->
            TransactionsScreen(
                // Single top: during the push animation a second tap would otherwise stack a
                // second copy of the form behind the first.
                onOpenTransaction = { id ->
                    navController.navigate(Destination.TransactionForm(transactionId = id)) {
                        launchSingleTop = true
                    }
                },
                // A transfer leg opens the transfer, not the movement form: editing one side of
                // a pair on a form that knows nothing about the other is how the two stop
                // agreeing about how much money moved.
                onOpenTransfer = { id ->
                    navController.navigate(Destination.TransferForm(transferId = id)) {
                        launchSingleTop = true
                    }
                },
                // And a purchase opens the trade behind it, for the same reason: the money is a
                // consequence of the units, and editing it on its own would make the two disagree.
                onOpenTrade = { holdingId, tradeId ->
                    navController.navigate(Destination.TradeForm(holdingId = holdingId, tradeId = tradeId)) {
                        launchSingleTop = true
                    }
                },
                onOpenFilters = {
                    navController.navigate(Destination.TransactionFilters) { launchSingleTop = true }
                },
                onOpenInbox = { navController.navigate(Destination.Inbox) { launchSingleTop = true } },
                onOpenSettings = { navController.openSettings() },
                shared = shared,
            )
        }
    }
    composable<Destination.TransactionFilters> {
        TransactionFiltersScreen(onDone = { navController.popBackStack() })
    }
}

/** Opens Shared where a notification or an invitation link asked for, once. */
@Composable
internal fun OpenShared(
    request: SharedRequest?,
    sharing: SharingNavigation,
    onOpened: () -> Unit,
) {
    LaunchedEffect(request) {
        if (request != null) {
            sharing.ask(request)
            sharing.open()
            onOpened()
        }
    }
}

@Composable
internal fun SharingNavigation.tabs(): List<CentsTabItem> =
    activeTabs(visible).map { tab ->
        CentsTabItem(key = tab.name, label = stringResource(tab.labelRes), iconRes = tab.iconRes)
    }

internal const val SHARED_WALLET_LINK_TAG = "sharedWalletLink"
internal const val SHARED_TAB_SWITCH_TAG = "sharedTabSwitch"
