package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.data.export.BackupParse
import io.github.anderescaray.cents.data.export.BackupReader
import io.github.anderescaray.cents.data.export.BackupWriter
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.backupRepository
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.entity.CategoryEntity
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.data.repository.RoomTransactionRepository
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.contribution
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class SharedLedgerTest {
    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private lateinit var db: CentsDatabase
    private lateinit var store: SharedStore
    private lateinit var ledger: SharedLedger
    private val transactions get() = RoomTransactionRepository(db.transactionDao(), db, clock)
    private var account = 0L
    private var food = 0L

    @Before
    fun setUp() =
        runTest {
            db = createTestDatabase()
            store = SharedStore(db, SharedSync({ MemorySecrets() }, null), clock)
            ledger = SharedLedger(db, store, clock)
            account = db.accountDao().insert(account(openingBalanceMinor = 100_000))
            food =
                db.categoryDao().insert(
                    CategoryEntity(
                        name = "Food",
                        kind = CategoryKind.EXPENSE,
                        colorArgb = 1,
                        createdAt = clock.instant(),
                    ),
                )
        }

    @After
    fun tearDown() = db.close()

    private suspend fun pay(
        cents: Long,
        date: String,
        kind: TransactionKind = TransactionKind.EXPENSE,
        category: Long? = food,
    ): Long =
        db.transactionDao().insert(
            TransactionEntity(
                accountId = account,
                categoryId = category,
                kind = kind,
                amountMinor = cents,
                currency = "EUR",
                date = LocalDate.parse(date),
                note = null,
                createdAt = clock.instant(),
                updatedAt = clock.instant(),
            ),
        )

    private suspend fun self() = store.load().selfId

    private suspend fun trip(house: Boolean = false): Space {
        val people = mapOf(self() to "Me") + listOf("b", "c", "d", "e").associateWith { it.uppercase() }
        return Space(newId(), "Trip", people, isHouse = house).also { store.add(it) }
    }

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

    private suspend fun balance() = db.accountDao().balanceOf(account)

    @Test
    fun `what the others pay back in September lowers August, and is nobody's income`() =
        runTest {
            val space = trip()
            val movement = pay(10_000, "2026-08-15")
            val dinner =
                SharedExpense(
                    "dinner",
                    "Dinner",
                    10_000,
                    self(),
                    equalShares(10_000, space.members.keys),
                    "Meals",
                    date = "2026-08-15",
                )
            ledger.share(movement, space.id, dinner)
            assertEquals(10_000L, spent("2026-08"))
            listOf("b", "c", "d", "e").forEach { who ->
                val debt =
                    store
                        .load()
                        .spaces
                        .getValue(space.id)
                        .payments()
                        .single { it.from == who }
                assertEquals(2_000L, debt.cents)
                val paid = debt.settle(debt.cents, date = LocalDate.parse("2026-09-03"))
                ledger.settle(space.id, paid, Booking.Record(account))
            }
            assertEquals(2_000L, spent("2026-08"))
            assertEquals(0L, earned("2026-09"))
            assertEquals(0L, spent("2026-09"))
            // Every movement is still the bank's: the balance is the real one.
            assertEquals(98_000L, balance())
            val meals =
                db
                    .transactionDao()
                    .observeTotalsByCategory(
                        TransactionKind.EXPENSE,
                        LocalDate.parse("2026-08-01"),
                        LocalDate.parse("2026-08-31"),
                        null,
                    ).first()
            assertEquals(listOf(food to 2_000L), meals.map { it.categoryId to it.totalMinor })
        }

    @Test
    fun `whoever owes records their spending on the day they pay`() =
        runTest {
            val space = trip()
            store.update(space.id) {
                it.save(
                    SharedExpense(
                        "d",
                        "Dinner",
                        10_000,
                        "b",
                        equalShares(10_000, space.members.keys),
                        date = "2026-08-15",
                    ),
                )
            }
            assertEquals(0L, spent("2026-08"))
            val mine =
                store
                    .load()
                    .spaces
                    .getValue(space.id)
                    .payments()
                    .single { it.from == self() }
            ledger.settle(
                space.id,
                mine.settle(mine.cents, date = LocalDate.parse("2026-09-03")),
                Booking.Record(account, food),
            )
            assertEquals(2_000L, spent("2026-09"))
            assertEquals(98_000L, balance())
        }

    @Test
    fun `deleting a repayment, or the movement behind it, gives the expense its cost back`() =
        runTest {
            val space = trip()
            val movement = pay(10_000, "2026-08-15")
            ledger.share(
                movement,
                space.id,
                SharedExpense("dinner", "Dinner", 10_000, self(), equalShares(10_000, space.members.keys)),
            )
            val received = pay(2_000, "2026-09-02", TransactionKind.INCOME, null)
            val debt =
                store
                    .load()
                    .spaces
                    .getValue(space.id)
                    .payments()
                    .single { it.from == "b" }
            val settlement = debt.settle(2_000)
            ledger.settle(space.id, settlement, Booking.Existing(received))
            assertEquals(8_000L, spent("2026-08"))
            val gone = ledger.erase(space.id, settlement.id)
            assertEquals(10_000L, spent("2026-08"))
            assertEquals(2_000L, earned("2026-09"))
            ledger.restore(gone)
            assertEquals(8_000L, spent("2026-08"))
            val row = checkNotNull(transactions.findById(received))
            transactions.deleteTransaction(received)
            assertEquals(10_000L, spent("2026-08"))
            transactions.restore(listOf(row))
            assertEquals(8_000L, spent("2026-08"))
        }

    @Test
    fun `the personal category used once is offered for the next one, and stays private`() =
        runTest {
            val space = trip()
            val people = equalShares(1_000, space.members.keys)
            ledger.share(
                pay(1_000, "2026-08-15"),
                space.id,
                SharedExpense("one", "One", 1_000, self(), people, "Meals"),
            )
            val next = pay(1_000, "2026-08-16", category = null)
            ledger.share(next, space.id, SharedExpense("two", "Two", 1_000, self(), people, "meals"))
            assertEquals(food, transactions.findById(next)?.categoryId)
            assertTrue(
                store.load().spaces.getValue(space.id).records().values.none {
                    "\"$food\"" in it ||
                        "categoryId" in it
                },
            )
        }

    @Test
    fun `an advance and a contribution are the household's, once, under one category`() =
        runTest {
            val space = trip(house = true)
            store.update(space.id) {
                it
                    .save(HouseEntry(HouseKind.OPEN, "j", 50_000, "2026-09-01", "Joint"))
                    .save(HouseEntry(HouseKind.PLAN, "j", 50_000, "2026-09-01", memberId = self()))
            }
            val shop = pay(8_000, "2026-09-05")
            ledger.advance(
                shop,
                space.id,
                HouseEntry(HouseKind.ADVANCE, "j", 8_000, "2026-09-05", memberId = self(), category = "Food"),
            )
            val put = HouseEntry(HouseKind.DEPOSIT, "j", 42_000, "2026-09-06", memberId = self())
            ledger.contribute(space.id, put, Booking.Record(account))
            val house =
                store
                    .load()
                    .spaces
                    .getValue(space.id)
                    .household
            assertEquals(92_000L, house.balanceCents)
            assertEquals(0L, house.ledger.contribution(self(), YearMonth.parse("2026-09")).due)
            assertEquals(50_000L, spent("2026-09"))
            val category =
                checkNotNull(db.categoryDao().findById(checkNotNull(transactions.findById(shop)?.categoryId)))
            assertEquals("Trip", category.name)
            ledger.unlink(shop, erase = true)
            assertEquals(food, transactions.findById(shop)?.categoryId)
            assertEquals(50_000L, spent("2026-09"))
        }

    @Test
    fun `a trip has a personal group, and archiving one archives the other`() =
        runTest {
            val space = trip()
            val group = checkNotNull(db.groupDao().ofSpace(space.id))
            assertEquals("Trip", group.name)
            store.update(space.id) { it.copy(name = "Rome").local { copy(archived = true) } }
            val after = checkNotNull(db.groupDao().ofSpace(space.id))
            assertEquals("Rome" to true, after.name to after.archived)
        }

    @Test
    fun `a space that goes takes its group along, or leaves it archived, and never a movement`() =
        runTest {
            listOf(false, true).forEach { keep ->
                val space = trip()
                val group = checkNotNull(db.groupDao().ofSpace(space.id))
                val dinner = pay(3_000, "2026-09-10")
                db.transactionDao().update(checkNotNull(db.transactionDao().findById(dinner)).copy(groupId = group.id))
                assertTrue(store.hasGroup(space.id))

                val deleted = store.remove(checkNotNull(store.load().spaces[space.id]), keepGroup = keep)
                assertEquals(group.id.takeUnless { keep }, deleted)

                val left = db.groupDao().findById(group.id)
                assertEquals(keep, left?.archived ?: false)
                assertEquals(keep, left != null)
                assertEquals("it is the owner's own from now on", null, left?.spaceId)
                assertEquals(group.id.takeIf { keep }, checkNotNull(transactions.findById(dinner)).groupId)
            }
        }

    @Test
    fun `a household refund never pays down an older personal split`() =
        runTest {
            val space = trip(house = true)
            store.update(space.id) { it.save(HouseEntry(HouseKind.OPEN, "j", 50_000, "2026-09-01", "Joint")) }
            ledger.share(
                pay(1_001, "2026-08-15"),
                space.id,
                SharedExpense("trip", "Trip", 1_001, self(), equalShares(1_001, space.members.keys)),
            )
            ledger.advance(
                pay(501, "2026-09-01"),
                space.id,
                HouseEntry(HouseKind.ADVANCE, "j", 501, "2026-09-01", memberId = self()),
            )
            val refund = HouseEntry(HouseKind.REFUND, "j", 501, "2026-09-02", memberId = self())
            ledger.repayHousehold(space.id, refund, Booking.Record(account))
            assertEquals(1_001L, spent("2026-08"))
            assertEquals(0L, spent("2026-09"))
            val erased = ledger.erase(space.id, refund.id)
            assertEquals(501L, spent("2026-09"))
            ledger.restore(erased)
            assertEquals(0L, spent("2026-09"))
        }

    @Test
    fun `a restored space needs recovery before its first sync`() =
        runTest {
            val space = trip()
            store.update(space.id) { it.local { copy(linked = true, user = "old", cursor = 42L) } }
            val backups = backupRepository(db, clock)
            val snapshot = backups.snapshot()
            store.edit { it.copy(spaces = emptyMap()) }
            backups.restore(snapshot)
            val restored = store.load().spaces.getValue(space.id)
            assertTrue(restored.local.lost)
            assertTrue(restored.local.user.isEmpty())
            assertEquals(0L, restored.local.cursor)
            assertEquals(space.records(), restored.records())
        }

    @Test
    fun `a backup brings back the space, the links and what was paid back`() =
        runTest {
            val space = trip()
            val movement = pay(10_000, "2026-08-15")
            ledger.share(
                movement,
                space.id,
                SharedExpense("dinner", "Dinner", 10_000, self(), equalShares(10_000, space.members.keys)),
            )
            val debt =
                store
                    .load()
                    .spaces
                    .getValue(space.id)
                    .payments()
                    .first()
            ledger.settle(space.id, debt.settle(2_000), Booking.Record(account))
            val backups = backupRepository(db, clock)
            val json = BackupWriter.toJson(backups.snapshot())
            val before = store.load()
            store.edit { it.copy(spaces = emptyMap()) }
            transactions.deleteTransaction(movement)
            assertNull(transactions.findById(movement))
            backups.restore((BackupReader.parse(json, CentsDatabase.VERSION) as BackupParse.Restorable).backup)
            assertEquals(
                before.spaces.getValue(space.id).records(),
                store
                    .load()
                    .spaces
                    .getValue(space.id)
                    .records(),
            )
            assertEquals(before.selfId, store.load().selfId)
            assertEquals(8_000L, spent("2026-08"))
        }

    @Test
    fun `a joint account is deleted whole, and the owner's movements and the other account stay`() =
        runTest {
            val space = trip(house = true)
            val advanced = pay(8_000, "2026-08-15")
            val put = pay(20_000, "2026-08-16")

            fun entry(
                kind: HouseKind,
                account: String,
                cents: Long,
                id: String,
            ) = HouseEntry(kind, account, cents, "2026-08-15", id = id, recordedAt = 1L)
            store.update(space.id) {
                val rule =
                    SharedRule("r", "Rent", 100, "", emptyMap(), Frequency.MONTHLY, "2030-01-01", accountId = "j")
                it
                    .save(entry(HouseKind.OPEN, "j", 50_000, "openJ").copy(name = "Joint"))
                    .save(entry(HouseKind.OPEN, "k", 1_000, "openK").copy(name = "Other"))
                    .save(entry(HouseKind.TRANSFER, "j", 5_000, "moved").copy(destination = "k"))
                    .copy(rules = mapOf("r" to rule))
            }
            ledger.advance(advanced, space.id, entry(HouseKind.ADVANCE, "j", 8_000, "adv").copy(memberId = self()))
            val deposit = entry(HouseKind.DEPOSIT, "j", 20_000, "dep").copy(memberId = self())
            ledger.contribute(space.id, deposit, Booking.Existing(put))
            val before = store.load().spaces.getValue(space.id)
            assertEquals(71_000L, before.household.balanceCents)

            val gone = ledger.eraseAccount(space.id, "j")
            val after = store.load().spaces.getValue(space.id)
            assertEquals(listOf("k"), after.household.accounts.map { it.id })
            assertEquals("what was moved to the other is still in it", 6_000L, after.household.balance("k"))
            assertEquals(6_000L, after.household.balanceCents)
            assertTrue(after.rules.isEmpty() && after.isHouse)
            assertTrue(ledger.links.first().isEmpty())
            assertEquals("back under its own category", food, db.transactionDao().findById(advanced)?.categoryId)
            assertEquals(72_000L, balance())

            ledger.restore(gone)
            val again = store.load().spaces.getValue(space.id)
            assertEquals(before.records(), again.records())
            assertEquals(mapOf("adv" to advanced, "dep" to put), ledger.links.first())
        }

    @Test
    fun `whoever is no administrator only deletes an account with nothing on it`() {
        val opened = HouseEntry(HouseKind.OPEN, "j", 0, "2026-08-15")
        val local = LocalState(linked = true, admin = false)
        val space = Space("s", "Home", mapOf("m" to "M"), isHouse = true, local = local).save(opened)
        assertTrue(space.canDeleteAccount("j"))
        assertFalse(space.save(HouseEntry(HouseKind.EXPENSE, "j", 100, "2026-08-15")).canDeleteAccount("j"))
    }

    @Test
    fun `limits outlive the account they were typed on while another one stays`() {
        val limit = HouseEntry(HouseKind.BUDGET, "j", 30_000, "2026-08-15", category = "Food", id = "limit")
        val both = Space("s", "Home", mapOf("m" to "M")).save(opened("j")).save(limit).save(opened("k"))
        val one = both.withoutAccount("j")
        assertEquals(listOf(limit.copy(accountId = "k")), one.household.entries.filter { it.id == "limit" })
        assertTrue(
            one
                .withoutAccount("k")
                .household.entries
                .isEmpty(),
        )
    }

    @Test
    fun `the joint total is what its accounts add up to, whatever arrives late`() {
        val late = HouseEntry(HouseKind.EXPENSE, "gone", 5_000, "2026-08-15")
        val space = Space("s", "Home", mapOf("m" to "M")).save(opened("k").copy(cents = 10_000)).save(late)
        assertEquals(10_000L, space.household.balanceCents)
    }

    @Test
    fun `an account with a charge to come is an administrator's to delete`() {
        val rule = SharedRule("r", "Rent", 100, "", emptyMap(), Frequency.MONTHLY, "2030-01-01", accountId = "j")
        val local = LocalState(linked = true, admin = false)
        val space = Space("s", "Home", mapOf("m" to "M"), local = local).save(opened("j"))
        assertFalse(space.copy(rules = mapOf("r" to rule)).canDeleteAccount("j"))
    }

    @Test
    fun `nothing is put into an account somebody deleted meanwhile`() =
        runTest {
            val space = trip()
            val deposit = HouseEntry(HouseKind.DEPOSIT, "j", 100, "2026-08-15", memberId = self())
            val refused = runCatching { ledger.contribute(space.id, deposit, Booking.None) }
            assertTrue(refused.exceptionOrNull() is Stale)
        }

    @Test
    fun `what another phone deletes lets go of the owner's movement`() =
        runTest {
            val space = trip()
            store.update(space.id) { it.save(opened("j")) }
            val put = pay(20_000, "2026-08-16")
            val deposit = HouseEntry(HouseKind.DEPOSIT, "j", 20_000, "2026-08-16", memberId = self(), id = "dep")
            ledger.contribute(space.id, deposit, Booking.Existing(put))
            assertEquals(mapOf("dep" to put), ledger.links.first())

            store.edit(queue = false) { book ->
                val known = book.spaces.getValue(space.id)
                book.copy(spaces = book.spaces + (space.id to known.withoutAccount("j")))
            }
            assertTrue(ledger.links.first().isEmpty())
            assertEquals(food, db.transactionDao().findById(put)?.categoryId)
        }

    private fun opened(account: String) =
        HouseEntry(HouseKind.OPEN, account, 0, "2026-08-15", name = account, id = "open$account")
}
