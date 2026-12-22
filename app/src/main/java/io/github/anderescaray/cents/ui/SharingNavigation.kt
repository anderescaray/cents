package io.github.anderescaray.cents.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.shared.SharedRequest
import io.github.anderescaray.cents.shared.SharedScreen
import io.github.anderescaray.cents.shared.SharedStore
import io.github.anderescaray.cents.shared.WithShared
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsTabItem
import io.github.anderescaray.cents.ui.feature.filters.TransactionFiltersScreen
import io.github.anderescaray.cents.ui.feature.transactions.TransactionsScreen
import io.github.anderescaray.cents.ui.navigation.Destination
import io.github.anderescaray.cents.ui.navigation.TopLevelTab
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

private val Context.sharingPreferences by preferencesDataStore("sharingNavigation")
private val showTab = booleanPreferencesKey("sharedTab")

internal data class SharingNavigation(
    val available: Boolean = false,
    val visible: Boolean = false,
    val open: () -> Unit = {},
    val activate: () -> Unit = {},
    val toggle: () -> Unit = {},
    /** Where Shared should open next, set from anywhere and cleared once it has. */
    val request: SharedRequest? = null,
    val ask: (SharedRequest?) -> Unit = {},
) {
    fun openSpace(id: String) {
        ask(SharedRequest(space = id))
        open()
    }
}

internal val LocalSharingNavigation = compositionLocalOf { SharingNavigation() }

@Composable
internal fun rememberSharingNavigation(open: () -> Unit): SharingNavigation {
    val preferences = LocalContext.current.applicationContext.sharingPreferences
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf<SharedRequest?>(null) }
    val enabled by remember(
        preferences,
    ) { preferences.data.map { it[showTab] == true } }.collectAsStateWithLifecycle(false)
    return SharingNavigation(
        available = true,
        visible = enabled,
        open = open,
        activate = { scope.launch { preferences.edit { if (it[showTab] == null) it[showTab] = true } } },
        toggle = { scope.launch { preferences.edit { it[showTab] = !enabled } } },
        request = request,
        ask = { request = it },
    )
}

@HiltViewModel
internal class SharedWalletModel
    @Inject
    constructor(
        store: SharedStore,
    ) : ViewModel() {
        /** What the owner owes across every space. What they are owed never hides it. */
        val owed =
            store.data.map { book ->
                val open = book.spaces.values.filter { !it.archived }
                open.sumOf { (-(it.balances()[book.selfId] ?: 0L)).coerceAtLeast(0L) }
            }

        val households = store.data.map { book -> book.spaces.values.filter { !it.archived && it.isHouse } }
    }

@Composable
internal fun SharedWalletEntry(personal: Money?) {
    val nav = LocalSharingNavigation.current
    if (!nav.available) return
    val model = hiltViewModel<SharedWalletModel>()
    val spaces by model.households.collectAsStateWithLifecycle(emptyList())
    val owed by model.owed.collectAsStateWithLifecycle(0L)
    val joint = Money(spaces.sumOf { it.household.balanceCents }, "EUR")
    val debt = if (owed > 0) stringResource(R.string.sh_owe, MoneyFormatter.format(Money(owed, "EUR"))) else null
    val held = if (spaces.isEmpty()) null else stringResource(R.string.sharing_joint, MoneyFormatter.format(joint))
    CentsListRow(
        title = stringResource(R.string.sharing_tab),
        onClick = nav.open,
        showChevron = true,
        subtitle = listOfNotNull(debt, held).joinToString("\n").ifBlank { null },
    )
    spaces.forEach { space ->
        space.household.accounts.forEach { account ->
            CentsListRow(
                title = account.name,
                subtitle = space.name,
                value = MoneyFormatter.format(Money(space.household.balance(account.id), "EUR")),
                onClick = { nav.openSpace(space.id) },
            )
        }
    }
    if (spaces.isNotEmpty() && personal?.currency == "EUR") {
        CentsListRow(title = stringResource(R.string.sharing_total, MoneyFormatter.format(personal + joint)))
    }
}

@Composable
internal fun SharedTabPreference() {
    val nav = LocalSharingNavigation.current
    if (nav.available) {
        CentsListRow(
            title = stringResource(if (nav.visible) R.string.sharing_disable else R.string.sharing_enable),
            onClick = nav.toggle,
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
    TopLevelTab.entries.filter { visible || it != TopLevelTab.SHARED }.map { tab ->
        CentsTabItem(key = tab.name, label = stringResource(tab.labelRes), iconRes = tab.iconRes)
    }
