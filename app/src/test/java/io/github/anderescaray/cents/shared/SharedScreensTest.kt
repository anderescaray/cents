package io.github.anderescaray.cents.shared

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.family.FamilyProjection
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.ui.feature.ViewModelKeeper
import io.github.anderescaray.cents.ui.feature.inbox.InboxContent
import io.github.anderescaray.cents.ui.feature.inbox.InboxUiState
import io.github.anderescaray.cents.ui.feature.transactions.TransactionsList
import io.github.anderescaray.cents.ui.feature.transactions.TransactionsUiState
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The shared screens over a real store, once in each language the app speaks. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedScreensTest(
    private val language: String,
) {
    @get:Rule
    val composeRule = createComposeRule()

    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private val viewModels = ViewModelKeeper()
    private lateinit var db: CentsDatabase
    private lateinit var store: SharedStore
    private lateinit var vm: SharedViewModel
    private lateinit var self: String

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
        db = createTestDatabase()
        val sync = SharedSync({ MemorySecrets() }, null)
        store = SharedStore(db, sync, clock)
        val family =
            FamilySharing(
                { MemorySecrets() },
                sync,
                FamilyProjection(unused(), unused(), unused(), unused(), unused(), unused(), clock),
            )
        vm =
            viewModels.keep(
                SharedViewModel(
                    store,
                    SharedLedger(db, store, clock),
                    SharedRefresh(store, family),
                    family,
                    RoomAccountRepository(db.accountDao(), db.transactionDao(), db, clock),
                    RoomCategoryRepository(db.categoryDao(), db, clock),
                ),
            )
        self = runBlocking { store.load().selfId }
    }

    @After
    fun tearDown() {
        try {
            viewModels.cancelAll()
            db.close()
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** Nothing is linked here, so nobody is ever shown the owner's own figures. */
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("${method.name} is not expected here")
        } as T

    private fun text(
        id: Int,
        vararg args: Any,
    ) = RuntimeEnvironment.getApplication().getString(id, *args)

    private fun space() = runBlocking { store.load().spaces.getValue(ID) }

    private fun trip() = Space(ID, "Lisbon", mapOf(self to "Ana", "bea" to "Bea"))

    private fun home() =
        Space(
            ID,
            "Home",
            mapOf(self to "Ana", "bea" to "Bea"),
            isHouse = true,
            categories = mapOf("food" to SpaceCategory("food", "Groceries")),
            household =
                Household(
                    listOf(
                        HouseEntry(HouseKind.OPEN, "joint", 50_000, "2026-09-01", name = "Joint"),
                        HouseEntry(HouseKind.EXPENSE, "joint", 1_250, "2026-09-19", name = "Baker", id = "bread"),
                    ),
                ),
        )

    private fun show(space: Space) {
        runBlocking { store.add(space) }
        composeRule.setContent {
            CentsTheme {
                val book by vm.book.collectAsStateWithLifecycle()
                book?.let { all -> all.spaces[ID]?.let { SpaceScreen(it, all, vm) {} } }
            }
        }
        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithText(space.name).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun glance(space: Space): SharedGlance {
        val book = SharedBook(self, mapOf(ID to space))
        return SharedGlance(
            movements = book.jointRows(),
            waiting = space.unfiled.map { JointRow(space, it) },
            self = self,
            file = { row, category -> vm.change(row.space) { it.saveNamed(row.entry.copy(category = category)) } },
        )
    }

    @Test
    fun `an expense is split between everyone, and what is owed is said`() {
        show(trip())
        composeRule.onNodeWithText(text(R.string.sh_expense)).performClick()
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("40")
        composeRule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextInput("Dinner")
        composeRule.onNodeWithText(text(R.string.sh_editor_save)).performClick()
        composeRule.waitUntil(TIMEOUT) { space().expenses.isNotEmpty() }

        assertEquals(mapOf(self to 2_000L, "bea" to -2_000L), space().balances())
        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithContentDescription("Dinner", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text(R.string.sh_detail_page_balances)).performClick()
        val debt = text(R.string.sh_payments_pays_you, "Bea")
        composeRule.onAllNodesWithText(debt, substring = true).onFirst().assertExists()
    }

    @Test
    fun `a joint purchase waits in the inbox, and is filed in one tap`() {
        runBlocking { store.add(home()) }
        composeRule.setContent {
            CentsTheme {
                InboxContent(
                    state = InboxUiState(today = LocalDate.of(2026, 9, 20), isLoading = false),
                    onBack = {},
                    onOpenTransaction = {},
                    onCategorize = { _, _ -> },
                    shared = glance(home()),
                )
            }
        }
        composeRule.onNodeWithText("Baker").assertExists()
        composeRule.onNodeWithText("Groceries").performClick()
        composeRule.waitUntil(TIMEOUT) { space().unfiled.isEmpty() }

        assertEquals(
            "food",
            space()
                .household.entries
                .first { it.id == "bread" }
                .category,
        )
    }

    @Test
    fun `joint movements join the list, and are told apart from the owner's`() {
        composeRule.setContent {
            CentsTheme {
                TransactionsList(
                    state = TransactionsUiState(isLoading = false, today = LocalDate.of(2026, 9, 20)),
                    onOpenTransaction = {},
                    onOpenTransfer = {},
                    onOpenTrade = { _, _ -> },
                    onOpenFilters = {},
                    onQueryChange = {},
                    onClearFilter = {},
                    shared = glance(home()),
                )
            }
        }
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Baker", substring = true))
        composeRule.onNodeWithText("Baker", substring = true).assertExists()
        composeRule.onNodeWithText(text(R.string.sh_filter_mine)).performClick()
        composeRule.onAllNodesWithText("Baker", substring = true).assertCountEquals(0)
    }

    companion object {
        private const val ID = "space"
        private const val TIMEOUT = 5_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "es")
    }
}
