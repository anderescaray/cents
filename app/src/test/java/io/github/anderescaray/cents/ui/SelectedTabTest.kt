package io.github.anderescaray.cents.ui

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.anderescaray.cents.ui.navigation.Destination
import io.github.anderescaray.cents.ui.navigation.TopLevelTab
import io.github.anderescaray.cents.ui.navigation.activeTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The tab the bar lights, driven by a real back stack rather than by a table of routes — this is
 * where `hasRoute` is actually asked, and a route carrying an argument (`AccountDetail(1)`) is
 * the case that would fail if the lookup only matched bare objects.
 *
 * Tab taps go through the app's own [switchToTab], because saving and restoring a tab's stack is
 * exactly what the answer has to survive: a screen no tab owns can be restored under a tab the
 * owner left several taps ago.
 *
 * The graph is a stand-in for the app's: real destinations, empty screens, so the test is about
 * navigation and not about what a screen renders.
 */
@RunWith(RobolectricTestRunner::class)
class SelectedTabTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var navController: NavHostController
    private var selected: TopLevelTab? = null
    private var sharedInBar by mutableStateOf(false)

    @Test
    fun `the app opens on Home, and the capsule lights it`() {
        start()

        assertEquals(TopLevelTab.HOME, selected)
    }

    @Test
    fun `an account's detail screen keeps the bar on Accounts`() {
        start()

        switchTo(TopLevelTab.ACCOUNTS)
        assertEquals(TopLevelTab.ACCOUNTS, selected)

        push(Destination.AccountDetail(accountId = 1))
        // It used to fall back to the first tab here, because a pushed destination matched no
        // tab at all — the bar said Transactions while an account was open.
        assertEquals(TopLevelTab.ACCOUNTS, selected)
    }

    @Test
    fun `a movement opened from an account leaves you in Accounts`() {
        start()

        switchTo(TopLevelTab.ACCOUNTS)
        push(Destination.AccountDetail(accountId = 1))
        push(Destination.TransactionForm(transactionId = 7))

        // The form belongs to no tab, so what it is standing on decides: the account's detail.
        assertEquals(TopLevelTab.ACCOUNTS, selected)
    }

    @Test
    fun `the same form opened from the list leaves you in Transactions`() {
        start()

        switchTo(TopLevelTab.ACCOUNTS)
        switchTo(TopLevelTab.TRANSACTIONS)
        push(Destination.TransactionForm(transactionId = 7))

        assertEquals(TopLevelTab.TRANSACTIONS, selected)
    }

    @Test
    fun `coming back to a tab whose form was left open lands on that tab, not the one you left`() {
        start()

        switchTo(TopLevelTab.ACCOUNTS)
        push(Destination.AccountDetail(accountId = 1))
        push(Destination.TransactionForm(transactionId = 7))

        switchTo(TopLevelTab.REPORTS)
        assertEquals(TopLevelTab.REPORTS, selected)

        // Accounts restores its saved stack, form and all. A single remembered "last owned tab"
        // would still be saying Reports here — the tab the owner had just left.
        switchTo(TopLevelTab.ACCOUNTS)
        assertEquals(TopLevelTab.ACCOUNTS, selected)
    }

    @Test
    fun `back from a tab root returns home rather than leaving the app`() {
        start()

        switchTo(TopLevelTab.REPORTS)
        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.waitForIdle()

        // Every tab sits on Home, which is what makes back mean something from a tab root.
        assertEquals(TopLevelTab.HOME, selected)
    }

    @Test
    fun `settings and the category list behind it belong to Home, where Settings opens from`() {
        start()

        switchTo(TopLevelTab.REPORTS)
        switchTo(TopLevelTab.HOME)
        push(Destination.Settings)
        push(Destination.Categories)
        push(Destination.CategoryEdit(categoryId = 3))

        assertEquals(TopLevelTab.HOME, selected)
    }

    @Test
    fun `settings opened from another tab opens in Home, and there is only ever one`() {
        start()

        switchTo(TopLevelTab.REPORTS)
        openSettings()
        assertEquals(TopLevelTab.HOME, selected)
        val first =
            navController.currentBackStack.value
                .last()
                .id

        // Left open with a screen on top, then asked for again from another tab: the same one.
        push(Destination.Categories)
        switchTo(TopLevelTab.ACCOUNTS)
        openSettings()

        val stack = navController.currentBackStack.value
        assertEquals(TopLevelTab.HOME, selected)
        assertEquals(first, stack.last().id)
        assertEquals(1, stack.count { it.destination.hasRoute(Destination.Settings::class) })
    }

    @Test
    fun `back from settings returns to the tab that opened it, as it was left`() {
        start()
        switchTo(TopLevelTab.ACCOUNTS)
        push(Destination.AccountDetail(accountId = 1))

        openSettings()
        leaveSettings()

        val stack = navController.currentBackStack.value
        assertEquals(TopLevelTab.ACCOUNTS, selected)
        assertTrue(stack.last().destination.hasRoute(Destination.AccountDetail::class))
        assertEquals(0, stack.count { it.destination.hasRoute(Destination.Settings::class) })

        // Home was saved at its first screen, not with Settings still in it.
        switchTo(TopLevelTab.HOME)
        assertTrue(
            navController.currentBackStack.value
                .last()
                .destination
                .hasRoute(Destination.Home::class),
        )
    }

    @Test
    fun `back from settings opened on Home stays on Home`() {
        start()

        openSettings()
        leaveSettings()

        assertEquals(TopLevelTab.HOME, selected)
        assertTrue(
            navController.currentBackStack.value
                .last()
                .destination
                .hasRoute(Destination.Home::class),
        )
    }

    @Test
    fun `asked for again from another tab, settings goes back to the newest one`() {
        start()
        switchTo(TopLevelTab.REPORTS)
        openSettings()
        push(Destination.Categories)

        switchTo(TopLevelTab.TRANSACTIONS)
        openSettings()
        leaveSettings()

        assertEquals(TopLevelTab.TRANSACTIONS, selected)
    }

    @Test
    fun `a trip through the capsule makes settings go back to Home`() {
        start()
        switchTo(TopLevelTab.REPORTS)
        openSettings()

        tap(TopLevelTab.ACCOUNTS)
        tap(TopLevelTab.HOME)
        leaveSettings()

        assertEquals(TopLevelTab.HOME, selected)
    }

    @Test
    fun `budgets belong to Reports now`() {
        start()

        switchTo(TopLevelTab.REPORTS)
        push(Destination.Budgets)

        assertEquals(TopLevelTab.REPORTS, selected)
    }

    @Test
    fun `when Shared is in the bar, Reports, Budgets, and Customize keep Home selected`() {
        start(shared = true)

        push(Destination.Reports)
        assertEquals(TopLevelTab.HOME, selected)
        val topOnReports =
            navController.currentBackStack.value
                .last()
                .destination
        assertFalse(
            "pushed Reports is not a tab root when Shared is in the bar",
            topOnReports.hasRoute(selected!!.destination::class),
        )

        push(Destination.Budgets)
        assertEquals(TopLevelTab.HOME, selected)

        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.waitForIdle()
        push(Destination.ReportsCustomize)
        assertEquals(TopLevelTab.HOME, selected)

        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.waitForIdle()
        assertEquals(TopLevelTab.HOME, selected)
        assertTrue(
            navController.currentBackStack.value
                .last()
                .destination
                .hasRoute(Destination.Home::class),
        )
    }

    @Test
    fun `when Shared is not in the bar, opening Shared from Wallet keeps Wallet selected`() {
        start(shared = false)

        switchTo(TopLevelTab.ACCOUNTS)
        push(Destination.Shared)

        assertEquals(TopLevelTab.ACCOUNTS, selected)
    }

    @Test
    fun `toggling Shared off while on Shared never leaves an orphaned tab selected`() {
        start(shared = true)

        switchTo(TopLevelTab.SHARED)
        assertEquals(TopLevelTab.SHARED, selected)

        sharedInBar = false
        composeRule.waitForIdle()

        assertEquals(TopLevelTab.HOME, selected)
        assertTrue(selected in activeTabs(sharedInBar = false))
    }

    @Test
    fun `toggling Shared on while on Reports moves selection cleanly to Home`() {
        start(shared = false)

        switchTo(TopLevelTab.REPORTS)
        assertEquals(TopLevelTab.REPORTS, selected)

        sharedInBar = true
        composeRule.waitForIdle()

        assertEquals(TopLevelTab.HOME, selected)
        assertTrue(selected in activeTabs(sharedInBar = true))
    }

    private fun start(shared: Boolean = false) {
        sharedInBar = shared
        composeRule.setContent {
            navController = rememberNavController()
            val backStack by navController.currentBackStack.collectAsState()
            val tab = backStack.selectedTab(sharedInBar = sharedInBar)
            SideEffect { selected = tab }

            NavHost(navController = navController, startDestination = Destination.Home) {
                composable<Destination.Home> {}
                composable<Destination.Transactions> {}
                composable<Destination.Shared> {}
                composable<Destination.Accounts> {}
                composable<Destination.Reports> {}
                composable<Destination.ReportsCustomize> {}
                composable<Destination.Settings> {}
                composable<Destination.AccountDetail> {}
                composable<Destination.Categories> {}
                composable<Destination.CategoryEdit> {}
                composable<Destination.TransactionForm> {}
                composable<Destination.Budgets> {}
            }
        }
        composeRule.waitForIdle()
    }

    /** What the tab bar does, saved stacks and all. */
    private fun switchTo(tab: TopLevelTab) {
        composeRule.runOnIdle { navController.switchToTab(tab.destination) }
        composeRule.waitForIdle()
    }

    private fun openSettings() {
        composeRule.runOnIdle { navController.openSettings() }
        composeRule.waitForIdle()
    }

    /** A tap on the capsule, which is not quite [switchTo]: the open tab's tap pops to its root. */
    private fun tap(tab: TopLevelTab) {
        composeRule.runOnIdle { navController.selectTab(tab, selected) }
        composeRule.waitForIdle()
    }

    /** Back from Settings, with the tab it recorded, the way its screen reads it. */
    private fun leaveSettings() {
        composeRule.runOnIdle {
            val settings =
                navController.currentBackStack.value.last {
                    it.destination.hasRoute(
                        Destination.Settings::class,
                    )
                }
            navController.leaveSettings(settings.settingsOrigin())
        }
        composeRule.waitForIdle()
    }

    private fun push(destination: Destination) {
        composeRule.runOnIdle { navController.navigate(destination) }
        composeRule.waitForIdle()
    }
}
