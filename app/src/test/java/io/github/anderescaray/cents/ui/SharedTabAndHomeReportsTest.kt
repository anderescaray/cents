package io.github.anderescaray.cents.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import io.github.anderescaray.cents.domain.model.CategorySpending
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.PeriodSummary
import io.github.anderescaray.cents.domain.model.ReportPeriod
import io.github.anderescaray.cents.domain.model.ReportScope
import io.github.anderescaray.cents.domain.model.SpendingBreakdown
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.ui.components.CentsTabBar
import io.github.anderescaray.cents.ui.components.tabTag
import io.github.anderescaray.cents.ui.feature.home.HOME_OPEN_REPORTS_ROW_TAG
import io.github.anderescaray.cents.ui.feature.home.HOME_REPORTS_BUTTON_TAG
import io.github.anderescaray.cents.ui.feature.home.HomeActions
import io.github.anderescaray.cents.ui.feature.home.HomeContent
import io.github.anderescaray.cents.ui.feature.home.HomeUiState
import io.github.anderescaray.cents.ui.feature.inbox.InboxUiState
import io.github.anderescaray.cents.ui.navigation.TopLevelTab
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h891dp")
class SharedTabAndHomeReportsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `classic bottom bar shows four tabs with Reports and center add button`() {
        var added = 0
        composeRule.setContent {
            CentsTheme {
                val sharing = SharingNavigation(available = true, visible = false)
                val items = sharing.tabs()
                assertEquals(4, items.size)
                CentsTabBar(
                    items = items,
                    selectedKey = TopLevelTab.HOME.name,
                    onSelect = {},
                    onAdd = { added++ },
                    addLabel = "Add a movement",
                )
            }
        }

        composeRule.onNodeWithTag(tabTag(TopLevelTab.HOME.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.TRANSACTIONS.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.REPORTS.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.ACCOUNTS.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.SHARED.name)).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Add a movement").assertIsDisplayed().performClick()
        assertEquals(1, added)
    }

    @Test
    fun `shared bottom bar keeps four tabs and center add button while replacing Reports with Shared`() {
        var added = 0
        composeRule.setContent {
            CentsTheme {
                val sharing = SharingNavigation(available = true, visible = true)
                val items = sharing.tabs()
                assertEquals(4, items.size)
                CentsTabBar(
                    items = items,
                    selectedKey = TopLevelTab.SHARED.name,
                    onSelect = {},
                    onAdd = { added++ },
                    addLabel = "Add a movement",
                )
            }
        }

        composeRule.onNodeWithTag(tabTag(TopLevelTab.HOME.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.TRANSACTIONS.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.SHARED.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.ACCOUNTS.name)).assertIsDisplayed()
        composeRule.onNodeWithTag(tabTag(TopLevelTab.REPORTS.name)).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Add a movement").assertIsDisplayed().performClick()
        assertEquals(1, added)
    }

    @Test
    fun `Home shows Reports header button and View reports row when onOpenReports is provided`() {
        var opened = 0
        composeRule.setContent {
            CentsTheme {
                HomeContent(
                    state = sampleHomeState(),
                    inbox = InboxUiState(isLoading = false),
                    actions = HomeActions(onOpenReports = { opened++ }),
                )
            }
        }

        composeRule.onNodeWithTag(HOME_REPORTS_BUTTON_TAG).assertIsDisplayed().performClick()
        assertEquals(1, opened)

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(HOME_OPEN_REPORTS_ROW_TAG))
        composeRule.onNodeWithText("View reports").assertIsDisplayed().performClick()
        assertEquals(2, opened)
    }

    @Test
    fun `Home hides Reports header button and View reports row when onOpenReports is null`() {
        composeRule.setContent {
            CentsTheme {
                HomeContent(
                    state = sampleHomeState(),
                    inbox = InboxUiState(isLoading = false),
                    actions = HomeActions(onOpenReports = null),
                )
            }
        }

        composeRule.onNodeWithTag(HOME_REPORTS_BUTTON_TAG).assertDoesNotExist()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Groceries"))
        composeRule.onNodeWithTag(HOME_OPEN_REPORTS_ROW_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("View reports").assertDoesNotExist()
    }

    @Test
    fun `MonthCard still offers View reports when nothing has been spent yet this month`() {
        var opened = 0
        composeRule.setContent {
            CentsTheme {
                HomeContent(
                    state = sampleHomeState(withSpending = false),
                    inbox = InboxUiState(isLoading = false),
                    actions = HomeActions(onOpenReports = { opened++ }),
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(HOME_OPEN_REPORTS_ROW_TAG))
        composeRule.onNodeWithText("View reports").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `SharedWalletEntry shows Shared link row inside a card when Shared is not in the bar`() {
        var opened = 0
        composeRule.setContent {
            CentsTheme {
                SharedWalletEntry(
                    state = SharedWalletState(sharedInBar = false, spaces = emptyList(), open = { opened++ }),
                    personal = Money(100_000, "EUR"),
                )
            }
        }

        composeRule.onNodeWithTag(SHARED_WALLET_LINK_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Shared").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `SharedWalletEntry renders nothing when Shared is in the bar and there are no households`() {
        val state = SharedWalletState(sharedInBar = true, spaces = emptyList())
        assertFalse(state.hasContent(Money(100_000, "EUR")))

        composeRule.setContent {
            CentsTheme {
                SharedWalletEntry(state = state, personal = Money(100_000, "EUR"))
            }
        }

        composeRule.onNodeWithTag(SHARED_WALLET_LINK_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("Shared").assertDoesNotExist()
        composeRule.onNodeWithText("SHARED").assertDoesNotExist()
    }

    @Test
    fun `SharedWalletEntry hides Shared link row and shows joint accounts in a card when Shared is in the bar`() {
        var openedSpace: String? = null
        val space = sampleHouseholdSpace()
        val state =
            SharedWalletState(
                sharedInBar = true,
                spaces = listOf(space),
                openSpace = { openedSpace = it },
            )
        assertTrue(state.hasContent(Money(100_000, "EUR")))

        composeRule.setContent {
            CentsTheme {
                SharedWalletEntry(state = state, personal = Money(100_000, "EUR"))
            }
        }

        composeRule.onNodeWithTag(SHARED_WALLET_LINK_TAG).assertDoesNotExist()
        composeRule.onNodeWithText("SHARED").assertIsDisplayed()
        composeRule.onNodeWithText("Joint Checking").assertIsDisplayed().performClick()
        assertEquals(space.id, openedSpace)
        composeRule.onNodeWithText("Including joint balances", substring = true).assertIsDisplayed()
    }

    @Test
    fun `SharedTabPreference renders switch card and toggles cleanly`() {
        var toggled = 0
        composeRule.setContent {
            CentsTheme {
                CompositionLocalProvider(
                    LocalSharingNavigation provides
                        SharingNavigation(available = true, visible = true, toggle = { toggled++ }),
                ) {
                    SharedTabPreference()
                }
            }
        }

        composeRule.onNodeWithText("SHARED").assertIsDisplayed()
        composeRule.onNodeWithText("Shared in bottom bar").assertIsDisplayed()
        composeRule
            .onNodeWithTag(SHARED_TAB_SWITCH_TAG)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            .performClick()
        assertEquals(1, toggled)
    }

    @Test
    fun `SharedTabMovedNotice shows one-time alert and dismisses on OK`() {
        var dismissed = 0
        composeRule.setContent {
            CentsTheme {
                SharedTabMovedNotice(
                    SharingNavigation(
                        available = true,
                        visible = true,
                        movedNotice = true,
                        dismissMovedNotice = { dismissed++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Shared is now in the bottom bar").assertIsDisplayed()
        composeRule
            .onNodeWithText("Reports and Budgets have moved to Home", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("OK").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun `activateSharedTabIfUnset triggers only on first activation and respects an explicit false`() =
        runTest {
            val firstStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder(), "first.preferences_pb") },
                )
            assertTrue(firstStore.activateSharedTabIfUnset())
            assertFalse(firstStore.activateSharedTabIfUnset())

            val optedOutStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder(), "opted_out.preferences_pb") },
                )
            optedOutStore.edit { it[booleanPreferencesKey("sharedTab")] = false }
            assertFalse(optedOutStore.activateSharedTabIfUnset())
        }

    private fun sampleHomeState(withSpending: Boolean = true): HomeUiState {
        val today = LocalDate.of(2026, 10, 15)
        val month = YearMonth.of(2026, 10)
        val scope = ReportScope(period = ReportPeriod.Month(month), currency = "EUR")
        val spending =
            if (withSpending) {
                SpendingBreakdown(
                    scope = scope,
                    slices =
                        listOf(
                            CategorySpending(
                                categoryId = 1L,
                                name = "Groceries",
                                colorArgb = 0xFF34C759.toInt(),
                                total = Money(50_000, "EUR"),
                                transactionCount = 2,
                                share = 1f,
                            ),
                        ),
                    total = Money(50_000, "EUR"),
                )
            } else {
                SpendingBreakdown(scope = scope, slices = emptyList(), total = Money.zero("EUR"))
            }
        return HomeUiState(
            today = today,
            hasAccounts = true,
            spending = spending,
            summary = PeriodSummary(income = Money(200_000, "EUR"), expenses = spending.total),
            isLoading = false,
        )
    }

    private fun sampleHouseholdSpace(): Space =
        Space(
            id = "house-1",
            name = "Home",
            members = mapOf("self" to "Alex", "partner" to "Sam"),
            isHouse = true,
            household =
                Household(
                    entries =
                        listOf(
                            HouseEntry(
                                kind = HouseKind.OPEN,
                                accountId = "joint-1",
                                cents = 250_000,
                                date = "2026-10-01",
                                name = "Joint Checking",
                            ),
                        ),
                ),
        )
}
