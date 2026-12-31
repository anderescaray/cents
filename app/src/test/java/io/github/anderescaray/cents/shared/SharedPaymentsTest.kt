package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.entity.CategoryEntity
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.family.FamilyProjection
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.ui.feature.ViewModelKeeper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** Everything the owner confirms about money between people, down to their own books. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SharedPaymentsTest {
    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private val today = LocalDate.now(clock)
    private val viewModels = ViewModelKeeper()
    private lateinit var db: CentsDatabase
    private lateinit var store: SharedStore
    private lateinit var ledger: SharedLedger
    private lateinit var vm: SharedViewModel
    private var account = 0L
    private var food = 0L
    private var self = ""

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = createTestDatabase()
        val sync = SharedSync({ MemorySecrets() }, null)
        store = SharedStore(db, sync, clock)
        ledger = SharedLedger(db, store, clock)
        val projection = FamilyProjection(unused(), unused(), unused(), unused(), unused(), unused(), clock)
        val family = FamilySharing({ MemorySecrets() }, sync, projection)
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
            account = db.accountDao().insert(account(openingBalanceMinor = 100_000L))
            food =
                db.categoryDao().insert(
                    CategoryEntity(
                        name = "Food",
                        kind = CategoryKind.EXPENSE,
                        colorArgb = 1,
                        createdAt = clock.instant(),
                    ),
                )
            self = store.load().selfId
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

    private suspend fun pay(
        cents: Long,
        date: String,
        kind: TransactionKind = TransactionKind.EXPENSE,
    ): Long =
        db.transactionDao().insert(
            TransactionEntity(
                accountId = account,
                categoryId = food.takeIf { kind == TransactionKind.EXPENSE },
                kind = kind,
                amountMinor = cents,
                currency = "EUR",
                date = LocalDate.parse(date),
                note = "Bank words",
                createdAt = clock.instant(),
                updatedAt = clock.instant(),
            ),
        )

    private suspend fun totals(month: String) =
        YearMonth.parse(month).let {
            db.transactionDao().observeTotalsBetween(it.atDay(1), it.atEndOfMonth()).first()
        }

    private suspend fun newRome(vararg others: String = arrayOf("laura")): Space =
        Space("rome", "Rome", mapOf(self to "Me") + others.associateWith { it }).also { store.add(it) }

    private suspend fun rome() = store.load().spaces.getValue("rome")

    private fun dinner(
        cents: Long,
        people: Set<String>,
        payer: String = self,
        id: String = "dinner",
    ) = SharedExpense(id, "Dinner", cents, payer, equalShares(cents, people), date = "2026-08-15", by = self)

    private suspend fun lauraOwes(cents: Long) {
        newRome()
        ledger.pay("rome", SharedExpense("lunch", "Lunch", cents, self, mapOf("laura" to cents)), Booking.None)
    }

    private suspend fun due() =
        store
            .load()
            .totals.dues
            .single()

    private fun refused(action: suspend () -> Unit) = assertThrows(Stale::class.java) { runBlocking { action() } }

    @Test
    fun `a dinner of 120 costs 120, then 90, then 30, whenever the others pay`() =
        runBlocking {
            val space = newRome("laura", "pablo", "sara")
            val movement = pay(12_000, "2026-08-15")
            val dinner = dinner(12_000, space.members.keys)
            ledger.share(movement, "rome", dinner)
            assertEquals(Effect(share = 3_000, change = 9_000), dinner.effectOn(self))
            assertEquals(12_000L, totals("2026-08").expenseMinor)

            fun payments() = runBlocking { store.load().totals.dues }
            ledger.settleDue(payments().first(), 3_000, LocalDate.parse("2026-09-03"), Booking.Record(account))
            assertEquals(9_000L, totals("2026-08").expenseMinor)
            payments().forEach {
                ledger.settleDue(it, it.cents, LocalDate.parse("2026-10-03"), Booking.Record(account))
            }
            assertEquals(3_000L, totals("2026-08").expenseMinor)
            assertEquals(0L, totals("2026-09").incomeMinor + totals("2026-10").incomeMinor)
            assertTrue(
                store
                    .load()
                    .totals.pending.settled,
            )
            // The space's own figures never moved: a repayment is neither a purchase nor a share.
            assertEquals(SpaceFigures(paid = 12_000, share = 3_000), rome().figures(self))
        }

    @Test
    fun `an individual debt is paid without touching the trip`() =
        runBlocking {
            lauraOwes(5_000)
            val debt = DirectDebt("laura", "Laura", 2_000, "Taxi", owesMe = false)
            ledger.recordDirectDebt(debt, "Me")
            val direct =
                store
                    .load()
                    .totals.dues
                    .single { it.direct }
            ledger.settleDue(direct, 1_000, today)
            val after = store.load().totals
            assertEquals(Pending(incoming = 5_000, outgoing = 1_000), after.pending)
            assertEquals(5_000L, after.inSpace("rome").incoming)
        }

    @Test
    fun `paying again what was already paid is refused`() =
        runBlocking {
            lauraOwes(3_000)
            val shown = due()
            ledger.settleDue(shown, 1_000, today)
            refused { ledger.settleDue(shown, 1_000, today) }
            assertEquals(2_000L, due().cents)
        }

    @Test
    fun `more than is owed is only taken as a new debt, whole and undoable`() =
        runBlocking {
            lauraOwes(3_000)
            val shown = due()
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { ledger.settleDue(shown, 5_000, today) }
            }
            val income = pay(5_000, "2026-09-10", TransactionKind.INCOME)
            val excess = ExcessDebt("Laura", "Extra", "Me")
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { ledger.settleDue(shown, 5_000, today, Booking.Existing(income), excess = excess) }
            }
            assertEquals(3_000L, due().cents)

            val written = ledger.settleDue(shown, 5_000, today, excess = excess)
            assertEquals(Pending(outgoing = 2_000), store.load().totals.pending)
            assertTrue(due().direct)
            ledger.undo(written)
            assertEquals(shown, due())
        }

    @Test
    fun `undoing a payment removes the movement made for it, and never the bank's`() =
        runBlocking {
            lauraOwes(3_000)
            val made = ledger.settleDue(due(), 3_000, today, Booking.Record(account))
            val id = checkNotNull(made.created)
            assertNotNull(db.transactionDao().findById(id))
            ledger.undo(made)
            assertNull(db.transactionDao().findById(id))

            val bank = pay(3_000, "2026-09-10", TransactionKind.INCOME)
            val linked = ledger.settleDue(due(), 3_000, today, Booking.Existing(bank))
            assertEquals(0L, totals("2026-09").incomeMinor)
            ledger.undo(linked)
            assertEquals(3_000L, totals("2026-09").incomeMinor)
            assertEquals(LocalDate.parse("2026-09-10"), db.transactionDao().findById(bank)?.date)
            assertEquals(3_000L, due().cents)
        }

    @Test
    fun `a movement changed or already used since it was shown is refused, and nothing is written`() =
        runBlocking {
            lauraOwes(3_000)
            val bank = pay(3_000, "2026-09-10", TransactionKind.INCOME)
            val row = checkNotNull(db.transactionDao().findById(bank))
            db.transactionDao().update(row.copy(amountMinor = 2_500))
            val shown = due()
            refused { ledger.settleDue(shown, 3_000, today, Booking.Existing(bank)) }
            assertEquals(shown, due())
            ledger.settleDue(shown, 2_500, today, Booking.Existing(bank))
            refused { ledger.settleDue(due(), 500, today, Booking.Existing(bank)) }
            assertEquals(500L, due().cents)
        }

    @Test
    fun `money lent and borrowed is a new debt only while nothing stands the other way`() =
        runBlocking {
            val lent = pay(4_000, "2026-09-01")
            val out = DirectMovement(lent, 4_000, "Loan", LocalDate.parse("2026-09-01"))
            ledger.newObligation(out, "laura", "Laura", before = 0, youLabel = "Me")
            assertEquals(4_000L, store.load().directBalanceWith("laura"))
            assertEquals(4_000L, totals("2026-09").expenseMinor)

            val income = pay(5_000, "2026-09-10", TransactionKind.INCOME)
            val back = DirectMovement(income, 5_000, "Back", LocalDate.parse("2026-09-10"))
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { ledger.newObligation(back, "laura", "Laura", before = 4_000, youLabel = "Me") }
            }
            refused { ledger.newObligation(back, "laura", "Laura", before = 0, youLabel = "Me") }
            assertEquals(4_000L, store.load().directBalanceWith("laura"))

            ledger.newObligation(back, "pablo", "Pablo", before = 0, youLabel = "Me")
            assertEquals(-5_000L, store.load().directBalanceWith("pablo"))
            // Borrowed money is nobody's income, and what Pablo lent does not pay Laura's debt.
            assertEquals(0L, totals("2026-09").incomeMinor)
            assertEquals(4_000L, totals("2026-09").expenseMinor)
        }

    @Test
    fun `an expense that has been paid back cannot be taken out from under the payment`() =
        runBlocking {
            newRome()
            val expense = dinner(3_000, setOf(self, "laura"))
            ledger.pay("rome", expense, Booking.None)
            val paid = ledger.settleDue(due(), 1_500, today)
            assertThrows(StillSettled::class.java) { runBlocking { ledger.erase("rome", "dinner") } }
            assertTrue("dinner" in rome().expenses)
            ledger.undo(paid)
            val gone = ledger.erase("rome", "dinner")
            assertTrue(
                store
                    .load()
                    .totals.pending.settled,
            )
            ledger.restore(gone)
            assertEquals(1_500L, due().cents)
        }

    @Test
    fun `an edit over somebody else's, or against the bank, is refused`() =
        runBlocking {
            newRome()
            val people = setOf(self, "laura")
            val opened = dinner(3_000, people)
            ledger.pay("rome", opened, Booking.None)
            store.update("rome") { it.save(opened.copy(title = "Supper")) }
            refused { ledger.edit("rome", opened, opened.copy(title = "Mine")) }

            val movement = pay(2_000, "2026-08-15")
            val linked = dinner(2_000, people, id = "linked")
            ledger.share(movement, "rome", linked)
            refused { ledger.edit("rome", linked, dinner(1_000, people, id = "linked")) }
            ledger.edit("rome", linked, linked.copy(shares = mapOf(self to 500L, "laura" to 1_500L)))
            assertEquals(1_500L, rome().expenses.getValue("linked").shares["laura"])
        }

    @Test
    fun `nobody who left the space is written into it`() =
        runBlocking {
            newRome()
            store.update("rome") { it.copy(members = it.members - "laura") }
            refused { ledger.pay("rome", dinner(3_000, setOf(self, "laura")), Booking.None) }
            assertTrue(rome().expenses.isEmpty())
        }

    @Test
    fun `a movement can still be tied to an expense of somebody taken out since`() =
        runBlocking {
            newRome()
            val dinner = dinner(3_000, setOf(self, "laura"))
            ledger.pay("rome", dinner, Booking.None)
            store.update("rome") { it.expel("laura", today, self) }
            assertFalse("laura" in rome().present)

            refused { ledger.pay("rome", dinner(1_000, setOf(self, "laura"), id = "new"), Booking.None) }
            val movement = pay(3_000, "2026-08-15")
            ledger.share(movement, "rome", rome().expenses.getValue("dinner"))
            assertEquals(
                movement,
                db
                    .sharedDao()
                    .linksTo("rome", "dinner")
                    .single()
                    .transactionId,
            )
            assertFalse("new" in rome().expenses)

            // Back under another entry, confirmed to be the same person.
            val lunch = dinner(2_000, setOf(self, "laura"), id = "lunch")
            store.update("rome") {
                it.save(lunch).copy(members = it.members + ("again" to "Laura")).confirm("laura", "again")
            }
            ledger.share(pay(2_000, "2026-08-16"), "rome", lunch)
            assertEquals(1, db.sharedDao().linksTo("rome", "lunch").size)
        }

    @Test
    fun `unlinking and deleting leave the bank's movement as it was`() =
        runBlocking {
            newRome()
            val movement = pay(3_000, "2026-08-15")

            // It stays in the owner's own group for the trip, which is theirs and not the bank's.
            suspend fun kept() = db.transactionDao().findById(movement)?.copy(groupId = null, updatedAt = Instant.EPOCH)
            val before = kept()
            ledger.share(movement, "rome", dinner(3_000, setOf(self, "laura")))
            ledger.unlink(movement, erase = false)
            assertTrue("dinner" in rome().expenses)
            assertEquals(before, kept())
            ledger.attach(movement, "rome", "dinner")
            refused { ledger.attach(movement, "rome", "dinner") }
            ledger.erase("rome", "dinner")
            assertEquals(before, kept())
        }

    @Test
    fun `a double tap writes once, and the form closes once`() =
        runBlocking {
            lauraOwes(3_000)
            val shown = due()
            val gate = CompletableDeferred<Unit>()
            var closed = 0
            repeat(2) {
                vm.settle({ closed++ }) {
                    gate.await()
                    settleDue(shown, 1_000, today)
                }
            }
            assertTrue(vm.saving.value)
            gate.complete(Unit)
            vm.saving.first { !it }
            assertEquals(2_000L, due().cents)
            assertEquals(1, closed)
            assertNotNull(vm.recorded.value)
        }

    @Test
    fun `a failure keeps the form open and says why`() =
        runBlocking {
            lauraOwes(3_000)
            val shown = due()
            ledger.settleDue(shown, 500, today)
            var closed = false
            vm.settle({ closed = true }) { settleDue(shown, 500, today) }
            vm.saving.first { !it }
            assertFalse(closed)
            assertEquals(R.string.sh_core_changed, vm.error.value)
            assertNull(vm.recorded.value)
        }

    @Test
    fun `putting a space away neither pays nor hides what is pending there`() =
        runBlocking {
            lauraOwes(3_000)
            store.update("rome") { it.local { copy(archived = true) } }
            val totals = store.load().totals
            assertEquals(Pending(incoming = 3_000), totals.pending)
            assertEquals(totals.pending, totals.archived)
        }

    @Test
    fun `an old phone's settings still open, and new ones survive a backup`() {
        val old = bookJson.decodeFromString<BookSettings>("""{"aliases":{"a":"b"},"later":1}""")
        assertFalse(old.byActivity)
        assertTrue(old.participants.isEmpty() && old.dismissed.isEmpty())
        val state = bookJson.decodeFromString<LocalState>("""{"pinned":true}""")
        assertTrue(state.pinned && !state.favorite)
        val new = old.copy(byActivity = true, participants = mapOf("rome" to setOf("a")), dismissed = setOf(3L))
        assertEquals(new, bookJson.decodeFromString<BookSettings>(bookJson.encodeToString(new)))
    }
}
