package io.github.anderescaray.cents.ui

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import io.github.anderescaray.cents.shared.WithShared
import io.github.anderescaray.cents.ui.feature.home.HomeScreen
import io.github.anderescaray.cents.ui.feature.inbox.InboxScreen
import io.github.anderescaray.cents.ui.navigation.Destination

/** Home, and the inbox it opens. */
internal fun NavGraphBuilder.homeRoutes(navController: NavHostController) {
    composable<Destination.Home> {
        val sharedInBar = LocalSharingNavigation.current.visible
        WithShared { shared ->
            HomeScreen(
                onAdd = { kind -> navController.openNewMovement(kind) },
                onTransfer = { navController.navigate(Destination.TransferForm()) { launchSingleTop = true } },
                onOpenSettings = { navController.openSettings() },
                onOpenInbox = { navController.navigate(Destination.Inbox) { launchSingleTop = true } },
                onOpenTransaction = { id ->
                    navController.navigate(
                        Destination.TransactionForm(transactionId = id),
                    ) { launchSingleTop = true }
                },
                onOpenPending = { navController.navigate(Destination.PendingCharges) { launchSingleTop = true } },
                onOpenMovements = { navController.openMovementsList() },
                onCreateAccount = { navController.navigate(Destination.AccountEdit()) { launchSingleTop = true } },
                onOpenReports =
                    if (sharedInBar) {
                        { navController.navigate(Destination.Reports) { launchSingleTop = true } }
                    } else {
                        null
                    },
                shared = shared,
            )
        }
    }
    // The uncategorized inbox (PRD §4.6), pushed from Home or from the movements list.
    composable<Destination.Inbox> {
        WithShared { shared ->
            InboxScreen(
                onBack = { navController.popBackStack() },
                shared = shared,
                // The full form, for a movement that needs more than a category.
                onOpenTransaction = { id ->
                    navController.navigate(
                        Destination.TransactionForm(transactionId = id),
                    ) { launchSingleTop = true }
                },
            )
        }
    }
}
