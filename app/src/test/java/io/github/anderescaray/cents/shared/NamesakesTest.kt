package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.sharedsync.Peer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Two people under one name, and who is asked about it. */
class NamesakesTest {
    private fun peer(
        person: String,
        admin: Boolean = false,
    ) = Peer("phone-$person", person, admin, "k")

    private val trip =
        Space("trip", "Rome", mapOf("ana" to "Ana", "bea" to "Bea", "again" to " béa"))
            .local { copy(linked = true, admin = false, peers = listOf(peer("ana", true), peer("bea"), peer("again"))) }

    @Test
    fun `of two phones only the last to arrive is asked`() {
        assertEquals("bea", trip.doubleOf("again"))
        assertNull(trip.doubleOf("bea"))
        assertNull(trip.doubleOf("ana"))
    }

    @Test
    fun `whoever joins under a name somebody typed is asked, until they answer`() {
        val typed = trip.local { copy(peers = listOf(peer("ana", true), peer("again"))) }

        assertEquals("bea", typed.doubleOf("again"))
        assertNull(typed.claim("again", "bea").doubleOf("again"))
        assertNull(typed.copy(members = typed.members + ("again" to "Bea Ruiz")).doubleOf("again"))
    }

    @Test
    fun `only an administrator is asked to confirm, and never about themselves`() {
        val asked = trip.claim("again", "bea")

        assertNull(asked.claimFor("ana"))
        assertEquals("again" to "bea", asked.local { copy(admin = true) }.claimFor("ana"))
        assertNull(trip.claim("again", "ana").local { copy(admin = true) }.claimFor("ana"))
    }

    @Test
    fun `an entry whose phone is let in again is apart once more`() {
        val dinner = SharedExpense("dinner", "Dinner", 1_000, "ana", mapOf("bea" to 1_000L))
        val one = trip.save(dinner).copy(merges = mapOf("bea" to "again"))

        assertEquals(-1_000L, one.forgettingPhones("bea").resolved.balances()["again"])
        assertEquals(-1_000L, one.resolved.balances()["bea"])
    }
}
