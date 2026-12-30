package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.contribution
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
        assertEquals(
            500L,
            house.household.ledger
                .contribution("bea", YearMonth.of(2027, 3))
                .due,
        )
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
