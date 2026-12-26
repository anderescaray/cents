package io.github.anderescaray.cents.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedContactListTest {
    private val lines =
        listOf(
            line("a", "Ana", Pending(incoming = 2_000L)),
            line("b", "Bea", Pending(outgoing = 2_000L)),
            line("c", "César", Pending(incoming = 2_000L, outgoing = 2_000L)),
            line("d", "Dani", Pending()),
        )

    @Test
    fun `somebody owed and owing the same is under both and never settled`() {
        assertEquals(listOf("Ana", "Bea", "César", "Dani"), names(PeopleFilter.ALL))
        assertEquals(listOf("Ana", "César"), names(PeopleFilter.OWE_ME))
        assertEquals(listOf("Bea", "César"), names(PeopleFilter.I_OWE))
        assertEquals(listOf("Dani"), names(PeopleFilter.SETTLED))
    }

    @Test
    fun `the search forgives case and accents and keeps to the filter`() {
        assertEquals(listOf("César"), names(PeopleFilter.ALL, "CESAR"))
        assertEquals(emptyList<String>(), names(PeopleFilter.SETTLED, "cesar"))
    }

    @Test
    fun `whoever has something pending goes first and then the name decides`() {
        val rome =
            Space(
                "rome",
                "Rome",
                mapOf("me" to "Me", "z" to "Zoe", "a" to "Ana"),
                expenses = mapOf("e" to bill("e", "me", "z")),
            )
        val book = SharedBook("me", mapOf("rome" to rome))

        assertEquals(listOf("Zoe", "Ana"), book.peopleLines().map { it.contact.name })
    }

    @Test
    fun `the order the owner gave wins over what is pending and over the name`() {
        val people = mapOf("me" to "Me", "z" to "Zoe", "z2" to "Zoe R", "a" to "Ana", "b" to "Bea")
        val rome = Space("rome", "Rome", people, expenses = mapOf("e" to bill("e", "me", "a")))
        val settings = BookSettings(aliases = mapOf("z2" to "z"), people = listOf("z2", "b"))
        val book = SharedBook("me", mapOf("rome" to rome), settings)

        assertEquals(
            "whoever is new goes last",
            listOf("Zoe", "Bea", "Ana"),
            book.peopleLines().map { it.contact.name },
        )
        assertEquals(listOf("z", "b", "a"), book.contacts().map { it.id })
    }

    @Test
    fun `a trip of three says no effect between two and a space of two does`() {
        val two = Space("two", "Flat", mapOf("me" to "Me", "a" to "Ana"), expenses = mapOf("e" to bill("e", "a", "me")))
        val three =
            Space(
                "three",
                "Trip",
                mapOf("me" to "Me", "a" to "Ana", "b" to "Bea"),
                expenses = mapOf("e" to bill("e", "a", "me")),
            )
        val book = SharedBook("me", mapOf("two" to two, "three" to three))
        val events = book.eventsWith(book.contacts().first { it.name == "Ana" }).associateBy { it.space.id }

        assertEquals(-1_000L, events.getValue("two").change)
        assertNull(events.getValue("three").change)
    }

    @Test
    fun `a payment nobody bought anything for is the group's arithmetic`() {
        val trip =
            Space(
                "trip",
                "Trip",
                mapOf("me" to "Me", "a" to "Ana", "b" to "Bea"),
                expenses = mapOf("e" to bill("e", "a", "me")),
            )

        assertFalse(trip.simplifies(Due("trip", Payment("me", "a", 1_000L), incoming = false)))
        assertTrue(trip.simplifies(Due("trip", Payment("me", "b", 1_000L), incoming = false)))
    }

    private fun names(
        filter: PeopleFilter,
        query: String = "",
    ) = lines.narrowed(query, filter).map { it.contact.name }

    private fun line(
        id: String,
        name: String,
        pending: Pending,
    ) = PersonLine(ContactEntry(id, name, setOf(id)), pending)

    private fun bill(
        id: String,
        payer: String,
        ower: String,
    ) = SharedExpense(id, id, 1_000L, payer, mapOf(ower to 1_000L), date = "2026-09-19")
}
