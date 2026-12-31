package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.contribution
import io.github.anderescaray.cents.sharedsync.Exchange
import io.github.anderescaray.cents.sharedsync.Peer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Taking somebody out of a space, and off the list of people. */
class RemovalTest {
    private val today = LocalDate.parse("2026-09-20")
    private val twice = Peer("phone-2", "bea-again", admin = false, key = "k")
    private val trip =
        Space("trip", "Rome", mapOf("me" to "Me", "bea" to "Bea", "bea-again" to "Bea"))
            .local { copy(linked = true, peers = listOf(Peer("phone-1", "bea", admin = false, key = "k"), twice)) }

    private fun dinner() = SharedExpense("dinner", "Dinner", 1_000, "me", mapOf("bea" to 1_000L), date = "2026-09-01")

    @Test
    fun `somebody who came in twice and did nothing leaves no trace`() {
        val left = trip.save(dinner()).expel("bea-again", today, "me")

        assertEquals(setOf("me", "bea"), left.members.keys)
        assertTrue(left.gone.isEmpty())
        assertEquals(setOf("bea"), left.connected)
        assertEquals(DELETED, left.changesSince(trip.save(dinner()))[memberRecord("bea-again")])
    }

    @Test
    fun `somebody with expenses goes, and what they owe does not`() {
        val before = trip.save(dinner())
        val left = before.expel("bea", today, "me")

        assertEquals(before.balances(), left.balances())
        assertFalse("bea" in left.present)
        assertFalse("bea" in left.newEditor("me", today, null).split.people)
        assertEquals("Bea", left.members["bea"])
        // It survives being stored and sent, and only an administrator may write it.
        assertEquals(left.gone, decodeSpace("trip", left.records()).gone)
        assertTrue((left.records().keys - before.records().keys).all(::isGuarded))
    }

    @Test
    fun `joining again brings them back`() {
        val left = trip.save(dinner()).expel("bea", today, "me")

        assertTrue("bea" in left.local { copy(peers = trip.local.peers) }.present)
        assertTrue("bea" in left.readmit("bea", "Bea").present)
    }

    @Test
    fun `nothing that comes round charges them again`() {
        val rent = SharedRule("rent", "Rent", 900, "me", mapOf("old-bea" to 900L), Frequency.MONTHLY, "2026-08-01")
        val gym = rent.copy(id = "gym", shares = mapOf("me" to 900L))
        val house =
            trip
                .copy(members = trip.members + ("old-bea" to "Bea"), merges = mapOf("old-bea" to "bea"))
                .copy(rules = listOf(rent, gym).associateBy { it.id })
                .save(HouseEntry(HouseKind.OPEN, "joint", 0, "2026-08-01", "Joint"))
                .save(HouseEntry(HouseKind.PLAN, "joint", 500, "2026-08-05", memberId = "bea", recordedAt = 1))
                .expel("bea", today, "me")

        assertEquals(null, house.rules.getValue("rent").next(today))
        assertEquals(gym, house.rules["gym"])
        // August's and September's had both fallen due by then.
        assertEquals(1_000L, house.owedBy2027())
    }

    private fun Space.owedBy2027() = household.ledger.contribution("bea", YearMonth.of(2027, 3)).due

    private fun plan(
        cents: Long,
        date: String,
    ) = HouseEntry(HouseKind.PLAN, "joint", cents, date, memberId = "bea")

    private fun home(vararg plans: HouseEntry) =
        plans.fold(
            trip.save(HouseEntry(HouseKind.OPEN, "joint", 0, "2026-08-01", "Joint")),
        ) { all, plan -> all.save(plan) }

    @Test
    fun `this month's contribution goes only if its day has not come`() {
        assertEquals(500L, home(plan(500, "2026-08-25")).expel("bea", today, "me").owedBy2027())
        assertEquals(1_000L, home(plan(500, "2026-08-20")).expel("bea", today, "me").owedBy2027())
        // The 31st falls on the last day of a shorter month.
        val end = LocalDate.parse("2026-09-30")
        assertEquals(1_000L, home(plan(500, "2026-08-31")).expel("bea", end, "me").owedBy2027())
    }

    @Test
    fun `a change agreed for later never happens, and does not keep the old one going`() {
        listOf(600L, 0L).forEach { next ->
            listOf("2026-10-05", "2026-11-05").forEach { from ->
                val left = home(plan(500, "2026-08-05"), plan(next, from)).expel("bea", today, "me")
                assertEquals("$next from $from", 1_000L, left.owedBy2027())
            }
        }
        assertEquals(0L, home(plan(500, "2026-11-05")).expel("bea", today, "me").owedBy2027())
    }

    @Test
    fun `what is agreed after coming back is not stopped by having been taken out`() {
        val left = home(plan(500, "2026-08-05"), plan(600, "2026-11-05")).expel("bea", today, "me")
        val back = left.readmit("bea", "Bea").save(plan(400, "2026-09-20"))

        // August at 500, and 400 a month from September to March.
        assertEquals(500L + 7 * 400L, back.owedBy2027())
        // An end somebody agreed stays.
        val agreed = home(plan(500, "2026-08-05"), plan(0, "2026-11-05")).save(plan(400, "2026-09-20"))
        assertEquals(500L + 2 * 400L, agreed.owedBy2027())
    }

    @Test
    fun `whoever joins again is in for good, and only an administrator writes it down`() {
        val left = trip.save(dinner()).expel("bea", today, "me")
        val answer =
            Exchange(
                accepted = true,
                cursor = 9,
                more = false,
                records = emptyList(),
                peers = trip.local.peers,
                self = "phone-0",
                admin = true,
            )
        val back = left.receive(answer)

        assertTrue(back.gone.isEmpty())
        assertEquals(
            DELETED,
            back
                .nextBatch()
                .local.outbox
                ?.changes
                ?.get(GONE + "bea")
                ?.value,
        )
        assertTrue("bea" in back.forgettingPhones("bea").present)
        assertEquals(setOf("bea"), left.receive(answer.copy(admin = false)).gone)
    }

    @Test
    fun `an update reads the space once from the beginning`() {
        val old = trip.local { copy(cursor = 40) }

        assertEquals(0L, old.readAgain().local.cursor)
        assertEquals(
            40L,
            old
                .readAgain()
                .local { copy(cursor = 40) }
                .readAgain()
                .local.cursor,
        )
    }

    @Test
    fun `somebody off the list is on it again once something is written with them`() {
        val paid = SharedExpense("paid", "", 1_000, "bea", mapOf("me" to 1_000L), settlement = true)
        val book = SharedBook("me", mapOf("trip" to trip.save(dinner()).save(paid)))
        val left = book.forget(book.contacts().single { it.id == "bea" })

        assertFalse("bea" in left.contacts().map { it.id })
        assertTrue("bea" in left.withDirectPeople(mapOf("bea" to "Bea"), "Me").contacts().map { it.id })
    }

    @Test
    fun `somebody settled goes off the list, and comes back when something is pending`() {
        val paid = SharedExpense("paid", "", 1_000, "bea", mapOf("me" to 1_000L), settlement = true)
        val book =
            SharedBook("me", mapOf("trip" to trip.save(dinner()).save(paid)))
                .withDirectPeople(mapOf("bea" to "Bea", "luis" to "Luis"), "Me")
        val left = book.contacts().fold(book) { all, contact -> all.forget(contact) }

        assertTrue(left.contacts().isEmpty())
        // Nothing keeps these two in the ledger between two people, and the space is not touched.
        assertEquals(
            setOf("me"),
            left.spaces
                .getValue(DIRECT_LEDGER_ID)
                .members.keys,
        )
        assertEquals(book.spaces["trip"], left.spaces["trip"])

        val again = trip.save(dinner())
        assertEquals(listOf("bea"), left.copy(spaces = mapOf("trip" to again)).contacts().map { it.id })
    }

    @Test
    fun `whoever is out of every space is on the list only while something is pending`() {
        val out = trip.save(dinner()).expel("bea", today, "me").expel("bea-again", today, "me")
        val paid = SharedExpense("paid", "", 1_000, "bea", mapOf("me" to 1_000L), settlement = true)

        assertEquals(listOf("bea"), SharedBook("me", mapOf("trip" to out)).contacts().map { it.id })
        assertTrue(SharedBook("me", mapOf("trip" to out.save(paid))).contacts().isEmpty())
    }
}
