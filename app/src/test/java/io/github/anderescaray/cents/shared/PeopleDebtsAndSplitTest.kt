package io.github.anderescaray.cents.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.entity.CategoryEntity
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.LinkRole
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.family.FamilyProjection
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.ui.feature.ViewModelKeeper
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w411dp-h2000dp")
class PeopleDebtsAndSplitTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private val viewModels = ViewModelKeeper()
    private lateinit var db: CentsDatabase
    private lateinit var store: SharedStore
    private lateinit var ledger: SharedLedger
    private lateinit var vm: SharedViewModel
    private var accountId = 0L
    private var foodCategoryId = 0L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = createTestDatabase()
        val sync = SharedSync({ MemorySecrets() }, null)
        store = SharedStore(db, sync, clock)
        ledger = SharedLedger(db, store, clock)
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
                    ledger,
                    SharedRefresh(store, family),
                    family,
                    RoomAccountRepository(db.accountDao(), db.transactionDao(), db, clock),
                    RoomCategoryRepository(db.categoryDao(), db, clock),
                ),
            )
        runBlocking {
            accountId = db.accountDao().insert(account(openingBalanceMinor = 100_000L))
            foodCategoryId =
                db.categoryDao().insert(
                    CategoryEntity(
                        name = "Food",
                        kind = CategoryKind.EXPENSE,
                        colorArgb = 1,
                        createdAt = clock.instant(),
                    ),
                )
        }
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

    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("${method.name} is not expected here")
        } as T

    private fun text(
        id: Int,
        vararg args: Any,
    ): String = RuntimeEnvironment.getApplication().getString(id, *args)

    private suspend fun insertMovement(
        cents: Long,
        date: String,
        kind: TransactionKind = TransactionKind.EXPENSE,
        categoryId: Long? = if (kind == TransactionKind.EXPENSE) foodCategoryId else null,
        note: String? = null,
    ): Long =
        db.transactionDao().insert(
            TransactionEntity(
                accountId = accountId,
                categoryId = categoryId,
                kind = kind,
                amountMinor = cents,
                currency = "EUR",
                date = LocalDate.parse(date),
                note = note,
                createdAt = clock.instant(),
                updatedAt = clock.instant(),
            ),
        )

    private suspend fun spent(month: String): Long {
        val period = YearMonth.parse(month)
        return db
            .transactionDao()
            .observeTotalsBetween(period.atDay(1), period.atEndOfMonth())
            .first()
            .expenseMinor
    }

    private suspend fun earned(month: String): Long {
        val period = YearMonth.parse(month)
        return db
            .transactionDao()
            .observeTotalsBetween(period.atDay(1), period.atEndOfMonth())
            .first()
            .incomeMinor
    }

    private suspend fun transactionCount(): Int =
        db
            .transactionDao()
            .observeBetween(LocalDate.of(2020, 1, 1), LocalDate.of(2030, 12, 31))
            .first()
            .size

    private fun movementModel(
        id: Long,
        cents: Long,
        date: String,
        kind: TransactionKind,
        note: String,
    ) = Transaction(
        id = id,
        accountId = accountId,
        categoryId = if (kind == TransactionKind.EXPENSE) foodCategoryId else null,
        kind = kind,
        amount = Money(cents, "EUR"),
        date = LocalDate.parse(date),
        note = note,
    )

    @Test
    fun `bilateral direct ledger never simplifies non-owner members against each other`() {
        val direct =
            Space(
                id = DIRECT_LEDGER_ID,
                name = "",
                members = mapOf("me" to "Me", "ana" to "Ana", "luis" to "Luis"),
                local = LocalState(direct = true, owner = "me"),
            ).save(SharedExpense("e1", "Ana owes me", 2_000L, "me", mapOf("ana" to 2_000L)))
                .save(SharedExpense("e2", "I owe Luis", 3_000L, "luis", mapOf("me" to 3_000L)))

        val payments = direct.payments()
        assertEquals(
            setOf(
                Payment(from = "ana", to = "me", cents = 2_000L),
                Payment(from = "me", to = "luis", cents = 3_000L),
            ),
            payments.toSet(),
        )
        assertTrue(payments.none { it.from == "ana" && it.to == "luis" })
        assertTrue(payments.none { it.from == "luis" && it.to == "ana" })

        val book = SharedBook("me", mapOf(direct.id to direct))
        assertEquals(2_000L, book.balancesWith("ana").values.sum())
        assertEquals(-3_000L, book.balancesWith("luis").values.sum())

        val migrated = direct.asPerson("me", "me-new").resolved
        assertEquals("me-new", migrated.local.owner)
        assertEquals(
            setOf(
                Payment(from = "ana", to = "me-new", cents = 2_000L),
                Payment(from = "me-new", to = "luis", cents = 3_000L),
            ),
            migrated.payments().toSet(),
        )

        val legacyDecoded = bookJson.decodeFromString<LocalState>("""{"direct":true}""")
        assertEquals("", legacyDecoded.owner)
        val roundTripped = bookJson.decodeFromString<LocalState>(bookJson.encodeToString(direct.local))
        assertEquals("me", roundTripped.owner)
    }

    @Test
    fun `multi-person expense split works without creating a shared space for equal and custom shares`() =
        runTest {
            val self = store.load().selfId
            val dinnerTx = insertMovement(6_000L, "2026-09-10", note = "Dinner")
            val people = mapOf("ana" to "Ana", "luis" to "Luis")

            ledger.shareWithPeople(
                movement = DirectMovement(dinnerTx, 6_000L, "Dinner", LocalDate.parse("2026-09-10")),
                people = people,
                shares = equalShares(6_000L, setOf(self, "ana", "luis")),
                youLabel = "Me",
            )

            val afterEqual = store.load()
            assertTrue(afterEqual.spaces.values.all { it.direct })
            assertEquals(2_000L, afterEqual.balancesWith("ana").values.sum())
            assertEquals(2_000L, afterEqual.balancesWith("luis").values.sum())
            val link = checkNotNull(db.sharedDao().link(dinnerTx))
            assertEquals(DIRECT_LEDGER_ID, link.spaceId)
            assertEquals(LinkRole.EXPENSE, link.role)

            val taxiTx = insertMovement(6_000L, "2026-09-12", note = "Taxi")
            ledger.shareWithPeople(
                movement = DirectMovement(taxiTx, 6_000L, "Taxi", LocalDate.parse("2026-09-12")),
                people = people,
                shares = mapOf(self to 1_000L, "ana" to 3_500L, "luis" to 1_500L),
                youLabel = "Me",
            )

            val afterCustom = store.load()
            assertEquals(5_500L, afterCustom.balancesWith("ana").values.sum())
            assertEquals(3_500L, afterCustom.balancesWith("luis").values.sum())
        }

    @Test
    fun `shared space stays isolated while combined People balance nets with outside income`() =
        runTest {
            val self = store.load().selfId
            val trip =
                Space(
                    id = "trip-1",
                    name = "Trip",
                    members = mapOf(self to "Me", "ana" to "Ana"),
                ).save(SharedExpense("e-trip", "Hotel", 4_000L, self, equalShares(4_000L, setOf(self, "ana"))))
            store.add(trip)

            val receivedTx = insertMovement(3_000L, "2026-09-15", kind = TransactionKind.INCOME, note = "Bizum Ana")
            ledger.newObligation(
                movement = DirectMovement(receivedTx, 3_000L, "Bizum Ana", LocalDate.parse("2026-09-15")),
                personId = "ana",
                personName = "Ana",
                before = 0L,
                youLabel = "Me",
            )

            val book = store.load()
            val tripAfter = book.spaces.getValue("trip-1")
            assertEquals(listOf(Payment(from = "ana", to = self, cents = 2_000L)), tripAfter.payments())
            assertEquals(2_000L, book.balancesWith("ana").getValue("trip-1"))
            assertEquals(-3_000L, book.directBalanceWith("ana"))
            assertEquals(-1_000L, book.balancesWith("ana").values.sum())
            assertEquals(0L, earned("2026-09"))
        }

    @Test
    fun `direct debts update person balance without creating any personal bank transaction`() =
        runTest {
            assertEquals(0, transactionCount())

            ledger.recordDirectDebt(
                debt =
                    DirectDebt(
                        personId = "ana",
                        personName = "Ana",
                        cents = 1_500L,
                        title = "Concert tickets",
                        owesMe = true,
                        date = LocalDate.parse("2026-09-10"),
                    ),
                youLabel = "Me",
            )
            ledger.recordDirectDebt(
                debt =
                    DirectDebt(
                        personId = "ana",
                        personName = "Ana",
                        cents = 500L,
                        title = "Coffee",
                        owesMe = false,
                        date = LocalDate.parse("2026-09-11"),
                    ),
                youLabel = "Me",
            )

            val book = store.load()
            assertEquals(0, transactionCount())
            assertEquals(1_000L, book.balancesWith("ana").values.sum())
            assertEquals(1_000L, book.directBalanceWith("ana"))
            val items =
                book.spaces
                    .getValue(DIRECT_LEDGER_ID)
                    .expenses.values
                    .sortedByDescending { it.date }
            assertEquals(2, items.size)
            assertEquals(1_000L, items.sumOf { it.impactWith(setOf("ana")) })

            val erased = ledger.erase(DIRECT_LEDGER_ID, items.first().id)
            assertEquals(
                1_500L,
                store
                    .load()
                    .balancesWith("ana")
                    .values
                    .sum(),
            )
            ledger.restore(erased)
            assertEquals(
                1_000L,
                store
                    .load()
                    .balancesWith("ana")
                    .values
                    .sum(),
            )
        }

    @Test
    fun `giving money to a person reconciles with future repayment and settles when already owing`() =
        runTest {
            val givenTx = insertMovement(5_000L, "2026-08-10", TransactionKind.EXPENSE, note = "Loan Ana")
            ledger.newObligation(
                movement = DirectMovement(givenTx, 5_000L, "Loan Ana", LocalDate.parse("2026-08-10")),
                personId = "ana",
                personName = "Ana",
                before = 0L,
                youLabel = "Me",
            )
            assertEquals(5_000L, spent("2026-08"))
            assertEquals(5_000L, store.load().directBalanceWith("ana"))
            assertEquals(LinkRole.EXPENSE, db.sharedDao().link(givenTx)?.role)

            val repaidTx = insertMovement(5_000L, "2026-09-05", TransactionKind.INCOME, note = "Repayment Ana")
            val owed =
                store
                    .load()
                    .totals.dues
                    .single()
            ledger.settleDue(owed, 5_000L, LocalDate.parse("2026-09-05"), Booking.Existing(repaidTx))
            assertEquals(0L, spent("2026-08"))
            assertEquals(0L, earned("2026-09"))
            assertEquals(0L, store.load().directBalanceWith("ana"))
            assertEquals(100_000L, db.accountDao().balanceOf(accountId))

            ledger.recordDirectDebt(
                debt = DirectDebt("luis", "Luis", 3_000L, "I owe Luis", owesMe = false),
                youLabel = "Me",
            )
            val paidLuisTx = insertMovement(2_000L, "2026-09-18", TransactionKind.EXPENSE, note = "Pay Luis")
            val owing =
                store
                    .load()
                    .totals.dues
                    .single()
            ledger.settleDue(owing, 2_000L, LocalDate.parse("2026-09-18"), Booking.Existing(paidLuisTx))
            assertEquals(LinkRole.PAID, db.sharedDao().link(paidLuisTx)?.role)
            assertEquals(-1_000L, store.load().directBalanceWith("luis"))
            assertEquals(2_000L, spent("2026-09"))
        }

    @Test
    fun `contacts adds a person, opens their sheet, and records a direct debt without bank movements`() {
        composeRule.setContent {
            CentsTheme {
                val book by vm.book.collectAsStateWithLifecycle()
                var adding by remember { mutableStateOf(false) }
                book?.let { Contacts(it, vm, adding, { on -> adding = on }) {} }
            }
        }
        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithText(text(R.string.sh_add_person)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text(R.string.sh_add_person)).performClick()
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Marta")
        composeRule.onAllNodesWithText(text(R.string.sh_add_person)).onLast().performClick()

        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithText(text(R.string.people_add_debt)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text(R.string.people_add_debt)).performClick()
        composeRule.onNodeWithTag(DIRECT_DEBT_AMOUNT_TAG).performTextInput("15")
        composeRule.onNodeWithTag(DIRECT_DEBT_CONCEPT_TAG).performTextInput("Tickets")
        composeRule
            .onNodeWithText(text(R.string.sh_save))
            .performScrollTo()
            .performClick()

        composeRule.waitUntil(TIMEOUT) {
            runBlocking {
                val book = store.load()
                val martaId = book.contacts().firstOrNull { it.name == "Marta" }?.id ?: return@runBlocking false
                book.directBalanceWith(martaId) == 1_500L
            }
        }
        assertEquals(0, runBlocking { transactionCount() })
    }

    @Test
    fun `person sheet shows combined total alongside separate shared space and outside breakdown`() {
        val self = runBlocking { store.load().selfId }
        val trip =
            Space(
                id = "trip-detail",
                name = "Trip",
                members = mapOf(self to "Me", "ana" to "Ana"),
            ).save(SharedExpense("t-d", "Hotel", 4_000L, self, equalShares(4_000L, setOf(self, "ana"))))
        runBlocking {
            store.add(trip)
            val incomeId = insertMovement(3_000L, "2026-09-15", TransactionKind.INCOME, note = "Bizum Ana")
            ledger.newObligation(
                movement = DirectMovement(incomeId, 3_000L, "Bizum Ana", LocalDate.parse("2026-09-15")),
                personId = "ana",
                personName = "Ana",
                before = 0L,
                youLabel = "Me",
            )
        }

        composeRule.setContent {
            CentsTheme {
                val book by vm.book.collectAsStateWithLifecycle()
                var adding by remember { mutableStateOf(false) }
                book?.let { Contacts(it, vm, adding, { on -> adding = on }) {} }
            }
        }
        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithText("Ana").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Ana").performClick()

        // Each origin with its own amount, and the net beside them rather than in their place.
        composeRule.onNodeWithText("Trip").assertExists()
        composeRule.onNodeWithText(text(R.string.sh_contacts_individual)).assertExists()
        listOf(2_000L, 3_000L, 1_000L).forEach { cents ->
            composeRule.onAllNodesWithText(euros(cents), substring = true).onFirst().assertExists()
        }
        composeRule.onNodeWithText("Bizum Ana").assertExists()
    }

    @Test
    fun `share movement splits expense across selected people without creating a space`() {
        val self = runBlocking { store.load().selfId }
        val trip =
            Space(
                id = "trip-ui",
                name = "Trip",
                members = mapOf(self to "Me", "ana" to "Ana", "luis" to "Luis"),
            )
        val expenseId =
            runBlocking {
                store.add(trip)
                insertMovement(6_000L, "2026-09-18", TransactionKind.EXPENSE, note = "Lunch")
            }
        val expenseTx = movementModel(expenseId, 6_000L, "2026-09-18", TransactionKind.EXPENSE, "Lunch")

        composeRule.setContent { CentsTheme { ShareMovementContent(expenseTx, vm) } }
        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithText(text(R.string.sh_split)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText(text(R.string.sh_split)).performClick()
        composeRule.onAllNodesWithText(text(R.string.sh_movement_split)).onLast().performClick()
        composeRule.onNodeWithText(text(R.string.sh_editor_individual)).performClick()
        composeRule.onNodeWithText("Ana").performScrollTo().performClick()
        composeRule.onNodeWithText("Luis").performScrollTo().performClick()
        composeRule.onNodeWithText(text(R.string.sh_editor_save_movement)).performClick()
        composeRule.waitUntil(TIMEOUT) {
            runBlocking { db.sharedDao().link(expenseId)?.spaceId == DIRECT_LEDGER_ID }
        }
        composeRule.waitUntil(TIMEOUT) {
            composeRule
                .onAllNodesWithText(text(R.string.sh_shared_with, "Ana, Luis"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        val book = runBlocking { store.load() }
        assertEquals(2_000L, book.directBalanceWith("ana"))
        assertEquals(2_000L, book.directBalanceWith("luis"))
    }

    @Test
    fun `share movement records income from a person without altering shared spaces`() {
        val self = runBlocking { store.load().selfId }
        val trip =
            Space(
                id = "trip-inc",
                name = "Trip",
                members = mapOf(self to "Me", "ana" to "Ana"),
            ).save(SharedExpense("t1", "Fuel", 4_000L, self, equalShares(4_000L, setOf(self, "ana"))))
        val incomeId =
            runBlocking {
                store.add(trip)
                insertMovement(3_000L, "2026-09-19", TransactionKind.INCOME, note = "From Ana")
            }
        val incomeTx = movementModel(incomeId, 3_000L, "2026-09-19", TransactionKind.INCOME, "From Ana")

        composeRule.setContent { CentsTheme { ShareMovementContent(incomeTx, vm) } }
        composeRule.waitUntil(TIMEOUT) {
            composeRule.onAllNodesWithText(text(R.string.people_received_chip)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText(text(R.string.people_received_chip)).performClick()
        composeRule.onNodeWithText(text(R.string.sh_movement_received)).performClick()
        composeRule.onNodeWithText("Ana").performClick()
        composeRule.onNodeWithText(text(R.string.sh_movement_borrowed)).performClick()
        assertEquals(null, runBlocking { db.sharedDao().link(incomeId) })
        composeRule.onNodeWithText(text(R.string.sh_movement_link)).performClick()
        composeRule.waitUntil(TIMEOUT) {
            runBlocking { db.sharedDao().link(incomeId)?.role == LinkRole.RECEIVED }
        }
        composeRule.waitUntil(TIMEOUT) {
            composeRule
                .onAllNodesWithText(text(R.string.people_from_label, "Ana"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        val finalBook = runBlocking { store.load() }
        assertEquals(2_000L, finalBook.balancesWith("ana").getValue("trip-inc"))
        assertEquals(-3_000L, finalBook.directBalanceWith("ana"))
        assertEquals(-1_000L, finalBook.balancesWith("ana").values.sum())
    }

    companion object {
        private const val TIMEOUT = 5_000L
    }
}
