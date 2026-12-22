package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.repository.CaptureMatcher
import io.github.anderescaray.cents.data.repository.FakeCaptureSettings
import io.github.anderescaray.cents.data.repository.RoomCaptureRecorder
import io.github.anderescaray.cents.data.repository.ruleRepository
import io.github.anderescaray.cents.domain.model.CaptureOutcome
import io.github.anderescaray.cents.domain.model.CaptureOutcome.IgnoreReason
import io.github.anderescaray.cents.domain.model.CaptureSettings
import io.github.anderescaray.cents.domain.model.CaptureSource
import io.github.anderescaray.cents.domain.model.JointTarget
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A bank's notification about a joint account, from the phone that heard it to everyone's. */
@RunWith(RobolectricTestRunner::class)
class JointCaptureTest {
    private val at = Instant.parse("2026-09-20T10:00:00Z")
    private val clock = Clock.fixed(at, ZoneOffset.UTC)
    private lateinit var db: CentsDatabase
    private lateinit var store: SharedStore

    @Before
    fun setUp() =
        runTest {
            db = createTestDatabase()
            store = SharedStore(db, SharedSync({ MemorySecrets() }, null), clock)
            val self = store.load().selfId
            val account = HouseEntry(HouseKind.OPEN, "joint", 50_000, "2026-09-01", name = "Joint")
            store.add(Space(HOME, "Home", mapOf(self to "Ana"), isHouse = true, household = Household(listOf(account))))
        }

    @After
    fun tearDown() = db.close()

    private suspend fun home() = store.load().spaces.getValue(HOME)

    private fun recorder(): RoomCaptureRecorder {
        val source = CaptureSource(BANK, "Bank", 0L, JointTarget(HOME, "joint"))
        val settings = FakeCaptureSettings(CaptureSettings(enabled = true, sources = listOf(source)))
        val matcher = CaptureMatcher(db, ruleRepository(db, clock), clock)
        val joint = SharedJointAccounts(store, clock)
        return RoomCaptureRecorder(settings, db.accountDao(), db.transactionDao(), matcher, clock, joint)
    }

    @Test
    fun `a payment goes to the joint account, waits for a category, and is nobody's own`() =
        runTest {
            val outcome = recorder().record(BANK, WORDS, at) as CaptureOutcome.RecordedJoint

            assertEquals("Joint · Home", outcome.accountName)
            assertEquals(47_660L, home().household.balance("joint"))
            assertEquals(listOf(outcome.entryId), home().unfiled.map { it.id })
            assertTrue(
                db
                    .transactionDao()
                    .observeAll()
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun `the words of the notification stay on the phone that heard it`() =
        runTest {
            val outcome = recorder().record(BANK, WORDS, at) as CaptureOutcome.RecordedJoint

            assertTrue("MARKET" in home().local.heard.getValue(outcome.entryId))
            assertFalse(home().records().values.any { "MARKET" in it.toString() })
        }

    @Test
    fun `two phones hearing the same notification leave one purchase`() =
        runTest {
            val mine = (recorder().record(BANK, WORDS, at) as CaptureOutcome.RecordedJoint).entryId
            val heard =
                home()
                    .household.entries
                    .first { it.id == mine }
            store.update(HOME) { it.save(heard.copy(id = "theirs", by = "bea", category = "food")) }

            assertEquals(47_660L, home().household.balance("joint"))
            assertTrue(home().unfiled.isEmpty())
        }

    @Test
    fun `an archived space takes nothing, and another currency is not guessed at`() =
        runTest {
            assertEquals(
                CaptureOutcome.Ignored(IgnoreReason.OTHER_CURRENCY),
                recorder().record(BANK, "Paid 10.00 USD at MARKET", at),
            )
            store.update(HOME) { it.local { copy(archived = true) } }
            assertEquals(CaptureOutcome.Ignored(IgnoreReason.NO_ACCOUNT), recorder().record(BANK, WORDS, at))
        }

    private companion object {
        const val HOME = "home"
        const val BANK = "es.example.bank"
        const val WORDS = "Compra en MARKET por 23,40 €"
    }
}
