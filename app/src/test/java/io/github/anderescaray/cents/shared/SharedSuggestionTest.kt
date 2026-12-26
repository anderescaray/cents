package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.LinkRole
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.SharedLink
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SharedSuggestionTest {
    /** A space where each of [debts] owes the owner that much, or is owed it when negative. */
    private fun space(
        id: String,
        names: Map<String, String>,
        debts: Map<String, Long>,
        local: LocalState = LocalState(direct = true, owner = "me"),
    ): Space =
        debts.entries.fold(Space(id, "Space $id", names + ("me" to "Yo"), local = local)) { space, (who, cents) ->
            val (payer, sharer) = if (cents > 0) "me" to who else who to "me"
            val amount = Math.abs(cents)
            space.save(SharedExpense("$id-$who", "", amount, payer, mapOf(sharer to amount), date = "2026-12-01"))
        }

    private fun book(vararg spaces: Space) = SharedBook("me", spaces.associateBy { it.id })

    private fun movement(
        note: String?,
        cents: Long = 2_000,
        kind: TransactionKind = TransactionKind.INCOME,
    ) = Transaction(7, 1, null, kind, Money(cents, "EUR"), LocalDate.parse("2026-12-20"), note)

    private fun SharedBook.names(
        note: String?,
        linked: Set<Long> = emptySet(),
    ) = suggestReturns(movement(note), linked).map { it.contact.id }

    private val laura = book(space("s", mapOf("l" to "Laura García"), mapOf("l" to 2_000L)))

    @Test
    fun `the exact amount from somebody the note names is suggested, with where it comes from`() {
        val found = laura.suggestReturns(movement("Bizum de LAURA GARCIA, cena"), emptySet()).single()
        assertEquals(laura.totals.dues.single(), found.due)
        assertEquals("Laura García", found.contact.name)
        assertEquals("Space s", found.spaceName)
        assertEquals(listOf("l"), laura.names("bizum de láura"))
    }

    @Test
    fun `money going out pays what the owner owes, and never the other way round`() {
        val owed = book(space("s", mapOf("l" to "Laura"), mapOf("l" to -2_000L)))
        val paid = movement("Bizum a Laura", kind = TransactionKind.EXPENSE)
        assertEquals(1, owed.suggestReturns(paid, emptySet()).size)
        assertTrue(owed.names("Bizum de Laura").isEmpty())
        assertTrue(laura.suggestReturns(paid, emptySet()).isEmpty())
    }

    @Test
    fun `another amount, currency or note is nothing`() {
        assertTrue(laura.suggestReturns(movement("Laura", 1_999), emptySet()).isEmpty())
        assertTrue(laura.suggestReturns(movement("Laura", 2_001), emptySet()).isEmpty())
        val dollars = movement("Laura").copy(amount = Money(2_000, "USD"))
        assertTrue(laura.suggestReturns(dollars, emptySet()).isEmpty())
        listOf(null, "", " · ", "Nómina").forEach { assertTrue(laura.names(it).isEmpty()) }
        assertTrue(book().names("Laura").isEmpty())
    }

    @Test
    fun `transfers, trades and what is already shared or dismissed are left alone`() {
        val kinds =
            listOf(
                movement("Laura").copy(transferId = 1),
                movement("Laura").copy(tradeId = 1),
                movement("Laura").copy(link = SharedLink("s", "x", LinkRole.EXPENSE)),
            )
        kinds.forEach { assertTrue(laura.suggestReturns(it, emptySet()).isEmpty()) }
        assertTrue(laura.names("Laura", linked = setOf(7)).isEmpty())
        assertEquals(1, laura.names("Laura", linked = setOf(8)).size)
        assertTrue(laura.copy(settings = BookSettings(dismissed = setOf(7))).names("Laura").isEmpty())
        assertEquals(1, laura.copy(settings = BookSettings(dismissed = setOf(8))).names("Laura").size)
    }

    @Test
    fun `a space this phone lost is out, an archived one is not`() {
        val debts = mapOf("l" to 2_000L)
        val names = mapOf("l" to "Laura")
        assertTrue(book(space("s", names, debts, LocalState(lost = true))).names("Laura").isEmpty())
        assertEquals(1, book(space("s", names, debts, LocalState(archived = true))).names("Laura").size)
    }

    @Test
    fun `a first name two people have is not enough, and the whole name is`() {
        val anas = mapOf("a" to "Ana López", "b" to "Ana Ruiz")
        val both = book(space("s", anas, mapOf("a" to 2_000L, "b" to 2_000L)))
        assertTrue(both.names("Bizum de Ana").isEmpty())
        assertEquals(listOf("b"), both.names("Bizum de Ana Ruiz"))
        assertTrue(both.names("Ruiz y Ana").isEmpty())
        // The other Ana makes it unsure even though she owes nothing.
        assertTrue(book(space("s", anas, mapOf("a" to 2_000L))).names("Bizum de Ana").isEmpty())
        val plain = book(space("s", mapOf("a" to "Ana", "b" to "Ana Ruiz"), mapOf("a" to 2_000L, "b" to 2_000L)))
        assertTrue(plain.names("Bizum de Ana").isEmpty())
        assertEquals(listOf("b"), plain.names("Bizum de Ana Ruiz"))
    }

    @Test
    fun `any name of a linked person names them, and they are one person`() {
        val here = space("s", mapOf("l" to "Laura"), mapOf("l" to 2_000L))
        val there = space("t", mapOf("m" to "Lau Pérez", "n" to "Laura P."), emptyMap())
        val apart = book(here, there)
        assertTrue(apart.names("Bizum de Laura").isEmpty())
        val linked = apart.link("l", "m").link("n", "m")
        assertEquals(listOf("m"), linked.names("Bizum de Laura"))
        assertEquals(listOf("m"), linked.names("Bizum de Lau Pérez"))
        assertEquals(
            "Lau Pérez",
            linked
                .suggestReturns(movement("Lau"), emptySet())
                .single()
                .contact.name,
        )
    }

    @Test
    fun `a name is a whole word of three letters or more`() {
        val people = mapOf("a" to "Ana", "e" to "Eva", "x" to "Al")
        val short = book(space("s", people, people.mapValues { 2_000L }))
        assertEquals(listOf("e"), short.names("Pago de Eva"))
        assertTrue(short.names("Pago al banco").isEmpty())
        assertTrue(short.names("Banana, evasión, Ana2").isEmpty())
        assertEquals(listOf("a"), short.names("(ana)"))
        assertEquals(listOf("l"), book(space("s", mapOf("l" to "Al Gore"), mapOf("l" to 2_000L))).names("de Al Gore"))
        assertTrue(book(space("s", mapOf("l" to "?"), mapOf("l" to 2_000L))).names("¿?").isEmpty())
    }

    @Test
    fun `every match is handed back, in the order the spaces have`() {
        val names = mapOf("l" to "Laura", "e" to "Eva")
        val debts = mapOf("l" to 2_000L)
        val twice = book(space("s", names, debts), space("t", names, mapOf("e" to 2_000L, "l" to 2_000L)))
        val found = twice.suggestReturns(movement("Laura y Eva"), emptySet())
        assertEquals(listOf("s" to "l", "t" to "e", "t" to "l"), found.map { it.due.spaceId to it.contact.id })
        assertEquals(found, twice.suggestReturns(movement("Laura y Eva"), emptySet()))
        val moved = twice.copy(settings = BookSettings(order = listOf("t", "s")))
        assertEquals(listOf("t", "s"), moved.suggestReturns(movement("Laura"), emptySet()).map { it.due.spaceId })
    }
}
