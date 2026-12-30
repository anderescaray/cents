package io.github.anderescaray.cents.sharedsync

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.family.familyProjection
import io.github.anderescaray.cents.shared.SharedExpense
import io.github.anderescaray.cents.shared.SharedStore
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.claim
import io.github.anderescaray.cents.shared.claimFor
import io.github.anderescaray.cents.shared.confirm
import io.github.anderescaray.cents.shared.doubleOf
import io.github.anderescaray.cents.shared.equalShares
import io.github.anderescaray.cents.shared.newId
import io.github.anderescaray.cents.shared.records
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock

/**
 * Two and three phones against the real PostgreSQL, GoTrue and PostgREST that
 * `supabase/local/run.sh` serves. Skipped, and reported as skipped, unless CENTS_STACK names them:
 *
 *     CENTS_STACK=http://127.0.0.1:55420 ./gradlew testDebugUnitTest --tests '*SupabaseStackTest'
 */
@RunWith(RobolectricTestRunner::class)
class SupabaseStackTest {
    private val url = System.getenv("CENTS_STACK").orEmpty()
    private val phones = mutableListOf<Phone>()

    private class Phone(
        server: SyncServer,
        val db: CentsDatabase = createTestDatabase(),
    ) {
        val sync = SharedSync({ MemorySecrets() }, server)
        val store = SharedStore(db, sync, Clock.systemUTC())
        val family = FamilySharing({ MemorySecrets() }, sync, familyProjection(db, Clock.systemUTC()))

        suspend fun look(id: String) =
            space(id).let { family.refresh(id, it.local.user, it.members.getValue(self()), it.local.peers) }

        suspend fun sees(id: String) =
            family
                .observe(id)
                .first()
                .shown.values
                .map { it.report }

        suspend fun space(id: String): Space = store.load().spaces.getValue(id)

        suspend fun self() = store.load().selfId
    }

    @Before
    fun needsTheStack() = assumeTrue("CENTS_STACK is not set", url.isNotBlank())

    @After
    fun tearDown() = phones.forEach { it.db.close() }

    private fun phone() = Phone(SyncServer(url, "local")).also { phones += it }

    private suspend fun Phone.trip(vararg others: String): String {
        val people = mapOf(self() to "Ada") + others.associateWith { it }
        return Space(newId(), "Trip", people).also { store.add(it) }.id
    }

    private suspend fun Phone.spend(
        id: String,
        title: String,
        cents: Long = 1_000,
        expense: String = newId(),
    ) = store.update(id) {
        it.save(SharedExpense(expense, title, cents, self(), equalShares(cents, it.members.keys)))
    }

    private suspend fun Phone.titles(id: String) =
        space(id)
            .expenses.values
            .map { it.title }
            .toSet()

    @Test
    fun `a second phone joins, both write offline, and both end with the same`() =
        runBlocking {
            val ada = phone()
            val id = ada.trip()
            ada.spend(id, "Dinner")
            val code = ada.store.invite(id)
            val bob = phone()
            assertEquals(id, bob.store.join(code, "Bob"))
            assertEquals("Trip", bob.space(id).name)
            assertEquals(setOf("Dinner"), bob.titles(id))
            ada.spend(id, "Taxi")
            bob.spend(id, "Museum")
            ada.store.refresh(id)
            bob.store.refresh(id)
            ada.store.refresh(id)
            assertEquals(setOf("Dinner", "Taxi", "Museum"), ada.titles(id))
            assertEquals(ada.space(id).records(), bob.space(id).records())
            assertFalse(ada.space(id).pending || bob.space(id).pending)
        }

    @Test
    fun `more than fits in one batch or one page all arrives`() =
        runBlocking {
            val ada = phone()
            val id = ada.trip()
            ada.store.update(id) { space ->
                (1..450).fold(space) { all, n ->
                    all.save(
                        SharedExpense(
                            "e$n",
                            "Expense $n",
                            100,
                            all.members.keys.first(),
                            equalShares(100, all.members.keys),
                        ),
                    )
                }
            }
            val bob = phone()
            bob.store.join(ada.store.invite(id), "Bob")
            assertEquals(450, bob.space(id).expenses.size)
        }

    @Test
    fun `an invitation is for one person, and a wrong one opens nothing`() =
        runBlocking<Unit> {
            val ada = phone()
            val id = ada.trip()
            val code = ada.store.invite(id)
            phone().store.join(code, "Bob")
            assertThrows(InvalidCode::class.java) { runBlocking { phone().store.join(code, "Eve") } }
            val revoked = ada.store.invite(id)
            ada.store.revoke(id)
            assertThrows(InvalidCode::class.java) { runBlocking { phone().store.join(revoked, "Eve") } }
        }

    @Test
    fun `whoever is disconnected reads nothing new, and what they paid stays`() =
        runBlocking {
            val ada = phone()
            val id = ada.trip()
            val bob = phone()
            bob.store.join(ada.store.invite(id), "Bob")
            bob.spend(id, "Museum")
            bob.store.refresh(id)
            ada.store.refresh(id)
            val user =
                ada
                    .space(id)
                    .local.peers
                    .single { it.person == bob.self() }
                    .user
            ada.store.disconnect(id, user)
            ada.spend(id, "Secret")
            ada.store.refresh(id)
            bob.store.refresh(id)
            assertTrue(bob.space(id).local.lost)
            assertEquals(setOf("Museum"), bob.titles(id))
            assertEquals(setOf("Museum", "Secret"), ada.titles(id))
            // The key was replaced: somebody new still reads all of it.
            val eve = phone()
            eve.store.join(ada.store.invite(id), "Eve")
            assertEquals(setOf("Museum", "Secret"), eve.titles(id))
        }

    @Test
    fun `somebody who came in twice is removed once, and can be invited again`() =
        runBlocking {
            val ada = phone()
            val id = ada.trip()
            val old = phone().also { it.store.join(ada.store.invite(id), "Bob") }
            val bob = phone().also { it.store.join(ada.store.invite(id), "Bob") }
            bob.spend(id, "Museum")
            bob.store.refresh(id)
            ada.store.refresh(id)
            assertEquals(3, ada.space(id).members.size)

            // Nobody shared anything with the first one but Bob's expense, which it took part in.
            ada.store.expel(id, old.self())
            old.store.refresh(id)
            bob.store.refresh(id)
            assertTrue(old.space(id).local.lost)
            assertEquals(setOf(ada.self(), bob.self()), bob.space(id).present.keys)
            assertEquals(ada.space(id).records(), bob.space(id).records())
            assertFalse(ada.space(id).pending)

            old.store.join(ada.store.invite(id), "Bob")
            ada.store.refresh(id)
            assertEquals(3, ada.space(id).present.size)

            // With nothing to their name, no trace is left.
            val eve = phone().also { it.store.join(ada.store.invite(id), "Eve") }
            ada.store.refresh(id)
            ada.store.expel(id, eve.self())
            bob.store.refresh(id)
            assertFalse(eve.self() in bob.space(id).members)
        }

    @Test
    fun `two phones of one person become one once the administrator says so`() =
        runBlocking {
            val ada = phone()
            val id = ada.trip()
            val old = phone().also { it.store.join(ada.store.invite(id), "Bob") }
            old.spend(id, "Museum")
            old.store.refresh(id)
            val bob = phone().also { it.store.join(ada.store.invite(id), "bob") }
            assertEquals(old.self(), bob.space(id).doubleOf(bob.self()))
            bob.store.update(id) { it.claim(bob.self(), old.self()) }
            bob.store.refresh(id)
            ada.store.refresh(id)
            assertEquals(bob.self() to old.self(), ada.space(id).claimFor(ada.self()))

            ada.store.same(id, old.self(), bob.self())
            old.store.refresh(id)
            bob.store.refresh(id)
            assertTrue(old.space(id).local.lost)
            listOf(ada, bob).forEach { phone ->
                val space = phone.space(id).resolved
                assertEquals(setOf(ada.self(), bob.self()), space.present.keys)
                assertEquals(500L, space.balances()[bob.self()])
                assertEquals(null, space.claimFor(phone.self()) ?: space.doubleOf(phone.self()))
            }
        }

    @Test
    fun `an offline participant becomes a phone once the administrator says so`() =
        runBlocking {
            val ada = phone()
            val id = ada.trip("bob-by-name")
            ada.spend(id, "Dinner")
            val bob = phone()
            bob.store.join(ada.store.invite(id), "Bob")
            bob.store.update(id) { it.claim(bob.self(), "bob-by-name") }
            bob.store.refresh(id)
            ada.store.refresh(id)
            assertEquals(0L, bob.space(id).resolved.balances()[bob.self()] ?: 0L)
            ada.store.update(id) { it.confirm("bob-by-name", bob.self()) }
            ada.store.refresh(id)
            bob.store.refresh(id)
            assertEquals(
                -500L,
                bob
                    .space(id)
                    .resolved
                    .balances()
                    .getValue(bob.self()),
            )
        }

    @Test
    fun `a lost phone's place is taken with its code, and only once`() =
        runBlocking<Unit> {
            val ada = phone()
            val id = ada.trip()
            ada.spend(id, "Dinner")
            val bob = phone()
            bob.store.join(ada.store.invite(id), "Bob")
            val code = ada.sync.createRecoveryCode(ada.self())
            val fresh = phone()
            fresh.store.recover(code)
            assertEquals(ada.self(), fresh.self())
            assertEquals(setOf("Dinner"), fresh.titles(id))
            assertTrue(fresh.space(id).admin)
            fresh.spend(id, "Taxi")
            fresh.store.refresh(id)
            bob.store.refresh(id)
            assertEquals(setOf("Dinner", "Taxi"), bob.titles(id))
            ada.store.refresh(id)
            assertTrue(ada.space(id).local.lost)
            assertThrows(InvalidCode::class.java) { runBlocking { phone().store.recover(code) } }
        }

    @Test
    fun `personal figures go to the one person chosen, and are taken back`() =
        runBlocking<Unit> {
            val ada = phone()
            val id = ada.trip()
            val bob = phone().also { it.store.join(ada.store.invite(id), "Bob") }
            val cleo = phone().also { it.store.join(ada.store.invite(id), "Cleo") }
            ada.store.refresh(id)
            ada.db.accountDao().insert(account(name = "Savings", openingBalanceMinor = 90_000))
            val reader =
                ada
                    .space(id)
                    .local.peers
                    .first { it.person == bob.self() }
            ada.family.grant(id, reader, ada.space(id).local.user, "Ada")

            listOf(bob, cleo).forEach { it.look(id) }
            assertEquals(listOf(90_000L), bob.sees(id).map { it.total })
            assertTrue(cleo.sees(id).isEmpty())
            // One way: looking at Ada's shows Ada nothing of Bob's.
            ada.look(id)
            assertTrue(ada.sees(id).isEmpty())

            ada.db.accountDao().insert(account(name = "Cash", openingBalanceMinor = 1_000))
            ada.look(id)
            bob.look(id)
            assertEquals(listOf(91_000L), bob.sees(id).map { it.total })

            ada.family.revoke(id, ada.space(id).local.user, reader.user)
            bob.look(id)
            assertTrue(bob.sees(id).isEmpty())
        }
}
