package io.github.anderescaray.cents.family

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.transaction
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomBudgetRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.data.repository.RoomPortfolioRepository
import io.github.anderescaray.cents.data.repository.RoomTransactionRepository
import io.github.anderescaray.cents.data.repository.ruleRepository
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.shared.Booking
import io.github.anderescaray.cents.shared.SharedLedger
import io.github.anderescaray.cents.shared.SharedStore
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** The figures of the books in [db], built as the app builds them. */
internal fun familyProjection(
    db: CentsDatabase,
    clock: Clock,
): FamilyProjection {
    val accounts = RoomAccountRepository(db.accountDao(), db.transactionDao(), db, clock)
    return FamilyProjection(
        accounts,
        RoomPortfolioRepository(db.holdingDao(), db.tradeDao(), db.holdingValueDao(), db.transactionDao(), accounts),
        RoomBudgetRepository(db.budgetDao(), db.transactionDao(), clock),
        RoomCategoryRepository(db.categoryDao(), db, clock),
        ruleRepository(db, clock),
        RoomTransactionRepository(db.transactionDao(), db, clock),
        clock,
    )
}

/** What one person shows another, and what a family adds up to. */
@RunWith(RobolectricTestRunner::class)
class FamilyReportTest {
    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private val month = YearMonth.of(2026, 9)
    private lateinit var db: CentsDatabase

    @Before
    fun setUp() {
        db = createTestDatabase()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `money put into the joint account is not spent twice`() =
        runTest {
            val store = SharedStore(db, SharedSync({ MemorySecrets() }, null), clock)
            val ledger = SharedLedger(db, store, clock)
            val self = store.load().selfId
            val own = db.accountDao().insert(account(openingBalanceMinor = 100_000))
            db.transactionDao().insert(transaction(own, amountMinor = 2_000, date = LocalDate.of(2026, 9, 3)))
            val open = HouseEntry(HouseKind.OPEN, "joint", 10_000, "2026-09-01", name = "Joint")
            val food = HouseEntry(HouseKind.EXPENSE, "joint", 8_000, "2026-09-05", name = "Groceries")
            store.add(Space("home", "Home", mapOf(self to "Ada"), true, household = Household(listOf(open, food))))
            val paid = HouseEntry(HouseKind.DEPOSIT, "joint", 50_000, "2026-09-10", memberId = self)
            ledger.contribute("home", paid, Booking.Record(own))

            val household =
                store
                    .load()
                    .spaces
                    .getValue("home")
                    .household
            val report = familyProjection(db, clock).snapshot("Ada")
            val family = consolidate(household, listOf(report), month)

            // 100 of joint money and 1000 of Ada's, less the 80 and the 20 that were really spent.
            assertEquals(110_000L - 8_000L - 2_000L, family.worth)
            assertEquals(10_000L, family.expenses)
            assertEquals(0L, family.income)
        }

    @Test
    fun `what the bank wrote is never part of what is shown`() =
        runTest {
            val own = db.accountDao().insert(account(openingBalanceMinor = 100_000))
            db.transactionDao().insert(
                transaction(own, note = "CARD 1234 AT CLINIC", date = LocalDate.of(2026, 9, 3)),
            )
            val sent = Json.encodeToString(familyProjection(db, clock).snapshot("Ada"))
            assertFalse("CLINIC" in sent)
        }
}
