package io.github.anderescaray.cents.ui.feature

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.portfolioRepository
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.domain.model.Account
import io.github.anderescaray.cents.domain.model.AccountType
import io.github.anderescaray.cents.domain.model.AssetClass
import io.github.anderescaray.cents.domain.model.BalanceOverTime
import io.github.anderescaray.cents.domain.model.BalancePoint
import io.github.anderescaray.cents.domain.model.CategorySpending
import io.github.anderescaray.cents.domain.model.Holding
import io.github.anderescaray.cents.domain.model.HoldingValue
import io.github.anderescaray.cents.domain.model.InvestmentAccount
import io.github.anderescaray.cents.domain.model.InvestmentOverview
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.MoneyFigures
import io.github.anderescaray.cents.domain.model.NetWorth
import io.github.anderescaray.cents.domain.model.PeriodComparison
import io.github.anderescaray.cents.domain.model.PeriodSummary
import io.github.anderescaray.cents.domain.model.ReportPeriod
import io.github.anderescaray.cents.domain.model.ReportScope
import io.github.anderescaray.cents.domain.model.SpendingBreakdown
import io.github.anderescaray.cents.domain.model.Trade
import io.github.anderescaray.cents.domain.model.TradeSide
import io.github.anderescaray.cents.domain.model.comparedWith
import io.github.anderescaray.cents.domain.usecase.positionOf
import io.github.anderescaray.cents.ui.components.AMOUNT_PRIVACY_BUTTON_TAG
import io.github.anderescaray.cents.ui.components.HIDDEN_AMOUNT
import io.github.anderescaray.cents.ui.components.INVESTED_FIGURE_TAG
import io.github.anderescaray.cents.ui.components.LocalHideAmounts
import io.github.anderescaray.cents.ui.components.LocalToggleHideAmounts
import io.github.anderescaray.cents.ui.components.NORMAL_FIGURE_TAG
import io.github.anderescaray.cents.ui.components.SETTINGS_BUTTON_TAG
import io.github.anderescaray.cents.ui.components.TOTAL_FIGURE_TAG
import io.github.anderescaray.cents.ui.feature.accounts.AccountsScreen
import io.github.anderescaray.cents.ui.feature.accounts.AccountsViewModel
import io.github.anderescaray.cents.ui.feature.home.HomeActions
import io.github.anderescaray.cents.ui.feature.home.HomeContent
import io.github.anderescaray.cents.ui.feature.home.HomeUiState
import io.github.anderescaray.cents.ui.feature.inbox.InboxUiState
import io.github.anderescaray.cents.ui.feature.investments.InvestmentsContent
import io.github.anderescaray.cents.ui.feature.investments.InvestmentsUiState
import io.github.anderescaray.cents.ui.feature.investments.formatReturn
import io.github.anderescaray.cents.ui.feature.investments.profitText
import io.github.anderescaray.cents.ui.feature.reports.ReportActions
import io.github.anderescaray.cents.ui.feature.reports.section.BalanceOverTimeSection
import io.github.anderescaray.cents.ui.feature.reports.section.PeriodComparisonSection
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Privacy mode hides displayed money amounts across Home, Wallet, Investments, and Reports while
 * keeping percentages, chart shapes, and labels visible and never leaking hidden values to
 * TalkBack.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h891dp")
class AmountPrivacyTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2026, 10, 15)
    private val month = YearMonth.of(2026, 10)
    private val clock = Clock.fixed(Instant.parse("2026-10-15T10:00:00Z"), ZoneOffset.UTC)

    @Test
    fun `home default figures toggle hides money amounts and keeps percentages visible`() {
        var hidden by mutableStateOf(false)
        val cashText = MoneyFormatter.format(eur(60_000))
        val investedText = MoneyFormatter.format(eur(40_000))
        val incomeText = MoneyFormatter.format(eur(200_000))
        val expensesText = MoneyFormatter.format(eur(80_000))
        val leftText = MoneyFormatter.format(eur(120_000))
        val groceriesText = MoneyFormatter.format(eur(50_000))

        composeRule.setContent {
            CentsTheme {
                CompositionLocalProvider(
                    LocalHideAmounts provides hidden,
                    LocalToggleHideAmounts provides { hidden = !hidden },
                ) {
                    HomeContent(
                        state = sampleHomeState(figures = MoneyFigures()),
                        inbox = InboxUiState(isLoading = false),
                        actions = HomeActions(),
                    )
                }
            }
        }

        // Visible state: eye button sits in SplitPartsCard with figures and percentages shown.
        composeRule.onAllNodesWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertContentDescriptionEquals("Hide amounts")
        composeRule.onNodeWithText(cashText).assertIsDisplayed()
        composeRule.onNodeWithText(investedText).assertIsDisplayed()
        composeRule.onNodeWithText("60%").assertIsDisplayed()
        composeRule.onNodeWithText("40%").assertIsDisplayed()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Groceries"))
        composeRule.onNodeWithText(leftText).assertIsDisplayed()
        composeRule.onNodeWithText(incomeText).assertIsDisplayed()
        composeRule.onNodeWithText(groceriesText).assertIsDisplayed()
        composeRule.onNodeWithText("62%").assertIsDisplayed()

        // Scroll back to top and tap eye button to hide amounts.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(AMOUNT_PRIVACY_BUTTON_TAG))
        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).performClick()

        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertContentDescriptionEquals("Show amounts")
        composeRule.onAllNodesWithText(cashText).assertCountEquals(0)
        composeRule.onAllNodesWithText(investedText).assertCountEquals(0)
        composeRule.onNodeWithText("60%").assertIsDisplayed()
        composeRule.onNodeWithText("40%").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(HIDDEN_AMOUNT).fetchSemanticsNodes().isNotEmpty())

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Groceries"))
        composeRule.onAllNodesWithText(leftText).assertCountEquals(0)
        composeRule.onAllNodesWithText(incomeText).assertCountEquals(0)
        composeRule.onAllNodesWithText(expensesText).assertCountEquals(0)
        composeRule.onAllNodesWithText(groceriesText).assertCountEquals(0)
        composeRule.onNodeWithText("62%").assertIsDisplayed()

        // Tap eye button again to restore every figure.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(AMOUNT_PRIVACY_BUTTON_TAG))
        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).performClick()

        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertContentDescriptionEquals("Hide amounts")
        composeRule.onNodeWithText(cashText).assertIsDisplayed()
        composeRule.onNodeWithText(investedText).assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Groceries"))
        composeRule.onNodeWithText(leftText).assertIsDisplayed()
        composeRule.onNodeWithText(groceriesText).assertIsDisplayed()
    }

    @Test
    fun `home with total figure puts eye in TotalCard and hides TalkBack description`() {
        var hidden by mutableStateOf(false)
        val totalText = MoneyFormatter.format(eur(100_000))

        composeRule.setContent {
            CentsTheme {
                CompositionLocalProvider(
                    LocalHideAmounts provides hidden,
                    LocalToggleHideAmounts provides { hidden = !hidden },
                ) {
                    HomeContent(
                        state = sampleHomeState(figures = MoneyFigures.ALL),
                        inbox = InboxUiState(isLoading = false),
                        actions = HomeActions(),
                    )
                }
            }
        }

        // Only one eye button (in TotalCard, not duplicated in SplitPartsCard or header).
        composeRule.onAllNodesWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(TOTAL_FIGURE_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(totalText).assertIsDisplayed()

        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).performClick()

        composeRule.onAllNodesWithText(totalText).assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription(totalText).assertCountEquals(0)
        assertTrue(composeRule.onAllNodesWithContentDescription("Amount hidden").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeRule.onAllNodesWithText(HIDDEN_AMOUNT).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `home with all figures disabled puts eye button in header and hides month figures`() {
        var hidden by mutableStateOf(false)
        val incomeText = MoneyFormatter.format(eur(200_000))
        val groceriesText = MoneyFormatter.format(eur(50_000))

        composeRule.setContent {
            CentsTheme {
                CompositionLocalProvider(
                    LocalHideAmounts provides hidden,
                    LocalToggleHideAmounts provides { hidden = !hidden },
                ) {
                    HomeContent(
                        state =
                            sampleHomeState(
                                figures = MoneyFigures(normal = false, invested = false, total = false),
                            ).copy(netWorth = null),
                        inbox = InboxUiState(isLoading = false),
                        actions = HomeActions(),
                    )
                }
            }
        }

        composeRule.onNodeWithTag(NORMAL_FIGURE_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(INVESTED_FIGURE_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(TOTAL_FIGURE_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(SETTINGS_BUTTON_TAG).assertIsDisplayed()
        composeRule.onAllNodesWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).assertIsDisplayed()

        composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).performClick()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Groceries"))
        composeRule.onAllNodesWithText(incomeText).assertCountEquals(0)
        composeRule.onAllNodesWithText(groceriesText).assertCountEquals(0)
        composeRule.onNodeWithText("62%").assertIsDisplayed()
    }

    @Test
    fun `wallet eye button masks net worth and account balances while keeping share percentages`() {
        val database = createTestDatabase()
        try {
            runBlocking {
                database.accountDao().insert(account(name = "Checking", openingBalanceMinor = 60_000))
                database
                    .accountDao()
                    .insert(account(name = "Broker", type = AccountType.BROKER, openingBalanceMinor = 40_000))
            }
            val totalText = MoneyFormatter.format(eur(100_000))
            val checkingText = MoneyFormatter.format(eur(60_000))
            val brokerText = MoneyFormatter.format(eur(40_000))
            var hidden by mutableStateOf(false)

            composeRule.setContent {
                CentsTheme {
                    CompositionLocalProvider(
                        LocalHideAmounts provides hidden,
                        LocalToggleHideAmounts provides { hidden = !hidden },
                    ) {
                        AccountsScreen(
                            onNewAccount = {},
                            onOpenAccount = {},
                            viewModel =
                                AccountsViewModel(
                                    RoomAccountRepository(
                                        database.accountDao(),
                                        database.transactionDao(),
                                        database,
                                        clock,
                                    ),
                                    portfolioRepository(database, clock),
                                ),
                        )
                    }
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodes(hasTestTag(AMOUNT_PRIVACY_BUTTON_TAG)).fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithContentDescription(totalText).assertIsDisplayed()
            composeRule.onNodeWithText("60%").assertIsDisplayed()
            composeRule.onNodeWithText("40%").assertIsDisplayed()

            composeRule.onNodeWithTag(AMOUNT_PRIVACY_BUTTON_TAG).performClick()

            composeRule.onAllNodesWithText(totalText).assertCountEquals(0)
            composeRule.onAllNodesWithContentDescription(totalText).assertCountEquals(0)
            composeRule.onAllNodesWithText(checkingText).assertCountEquals(0)
            composeRule.onAllNodesWithText(brokerText).assertCountEquals(0)
            composeRule.onNodeWithText("60%").assertIsDisplayed()
            composeRule.onNodeWithText("40%").assertIsDisplayed()
            assertTrue(composeRule.onAllNodesWithText(HIDDEN_AMOUNT).fetchSemanticsNodes().isNotEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun `investment profit masks euro amount while keeping percentage return visible`() {
        val ratioText = formatReturn(0.2)
        assertEquals("$HIDDEN_AMOUNT · $ratioText", profitText(eur(20_000), 0.2, hidden = true))

        val broker = Account(2, "Trade Republic", AccountType.BROKER, "EUR", Money.zero("EUR"), 0, false, 0)
        val fund = Holding(5, broker.id, AssetClass.INDEX_FUND, "World fund", "EUR", null)
        val position =
            positionOf(
                fund,
                listOf(Trade(1, fund.id, TradeSide.BUY, eur(100_000), today, null)),
                listOf(HoldingValue(1, fund.id, today.plusDays(7), eur(120_000))),
            )
        val investmentAccount = InvestmentAccount(broker, cash = eur(30_000), positions = listOf(position))
        val profitMoneyText = MoneyFormatter.formatSigned(eur(20_000))

        composeRule.setContent {
            CentsTheme {
                CompositionLocalProvider(LocalHideAmounts provides true) {
                    InvestmentsContent(
                        state =
                            InvestmentsUiState(
                                loading = false,
                                overview = InvestmentOverview("EUR", listOf(investmentAccount)),
                            ),
                    )
                }
            }
        }

        composeRule.onNodeWithText("$HIDDEN_AMOUNT · $ratioText").assertIsDisplayed()
        composeRule.onAllNodesWithText(profitMoneyText, substring = true).assertCountEquals(0)
    }

    @Test
    fun `reports hide balance line semantics and comparison amounts while keeping percentage change`() {
        val period = ReportPeriod.Month(month)
        val scope = ReportScope(period = period, currency = "EUR")
        val balance =
            BalanceOverTime(
                period = period,
                opening = eur(100_000),
                points = listOf(BalancePoint(today, eur(125_000))),
                activeDays = 1,
            )
        val comparison =
            PeriodComparison(
                scope = scope,
                ranges = period.comparedWith(LocalDate.of(2026, 11, 1)),
                current = PeriodSummary(income = eur(200_000), expenses = eur(75_000)),
                before = PeriodSummary(income = eur(200_000), expenses = eur(100_000)),
            )
        val openingText = MoneyFormatter.format(eur(100_000))
        val closingText = MoneyFormatter.format(eur(125_000))
        val spentNowText = MoneyFormatter.format(eur(75_000))

        composeRule.setContent {
            CentsTheme {
                CompositionLocalProvider(LocalHideAmounts provides true) {
                    androidx.compose.foundation.layout.Column {
                        BalanceOverTimeSection(balance).Content(ReportActions(onDrillDown = {}))
                        PeriodComparisonSection(comparison).Content(ReportActions(onDrillDown = {}))
                    }
                }
            }
        }

        composeRule.onNode(hasContentDescription("Balance line. Amounts are hidden.")).assertExists()
        composeRule.onAllNodesWithContentDescription(openingText, substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription(closingText, substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText(spentNowText).assertCountEquals(0)
        composeRule.onNodeWithText("−25%").assertExists()
    }

    private fun sampleHomeState(figures: MoneyFigures): HomeUiState {
        val scope = ReportScope(period = ReportPeriod.Month(month), currency = "EUR")
        val spending =
            SpendingBreakdown(
                scope = scope,
                slices =
                    listOf(
                        CategorySpending(
                            categoryId = 1L,
                            name = "Groceries",
                            colorArgb = 0xFF34C759.toInt(),
                            total = eur(50_000),
                            transactionCount = 2,
                            share = 0.625f,
                        ),
                        CategorySpending(
                            categoryId = 2L,
                            name = "Dining",
                            colorArgb = 0xFFFF9500.toInt(),
                            total = eur(30_000),
                            transactionCount = 1,
                            share = 0.375f,
                        ),
                    ),
                total = eur(80_000),
            )
        return HomeUiState(
            today = today,
            hasAccounts = true,
            spending = spending,
            summary = PeriodSummary(income = eur(200_000), expenses = eur(80_000)),
            netWorth =
                NetWorth(
                    currency = "EUR",
                    normal = eur(60_000),
                    invested = eur(40_000),
                    inArchivedAccounts = Money.zero("EUR"),
                ),
            figures = figures,
            isLoading = false,
        )
    }

    private fun eur(minor: Long) = Money(minor, "EUR")
}
