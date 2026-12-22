package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.sharedsync.Exchange
import io.github.anderescaray.cents.sharedsync.Received
import io.github.anderescaray.cents.sharedsync.WriteMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SharedBookTest {
    private val people = mapOf("a" to "A", "b" to "B", "c" to "C")
    private val space = Space("trip", "Trip", people, local = LocalState(linked = true, budgets = mapOf("" to 50_000)))
    private val dinner = SharedExpense("d", "Dinner", 100, "a", equalShares(100, people.keys))

    private fun answer(
        vararg records: Received,
        accepted: Boolean = true,
    ) = Exchange(accepted, 9, false, records.toList(), emptyList(), "u", true)

    @Test
    fun `the odd cent and a partial payment balance exactly`() {
        assertEquals(mapOf("a" to 34L, "b" to 33L, "c" to 33L), dinner.shares)
        val original = space.save(dinner)
        assertEquals(0L, original.balances().values.sum())
        val partial = original.save(original.payments().first().settle(10))
        assertEquals(original.payments().sumOf { it.cents } - 10L, partial.payments().sumOf { it.cents })
        val paid = partial.payments().fold(partial) { state, p -> state.save(p.settle(p.cents)) }
        assertTrue(paid.payments().isEmpty())
    }

    @Test
    fun `the payer may be left out, and a refund takes the share back`() {
        val gift = SharedExpense("g", "Gift", 60, "a", equalShares(60, setOf("b", "c")))
        assertEquals(mapOf("a" to 60L, "b" to -30L, "c" to -30L), space.save(gift).balances())
        val back = gift.copy(id = "r", cents = 20, shares = equalShares(20, setOf("b", "c")), refund = true)
        val after = space.save(gift).save(back)
        assertEquals(mapOf("a" to 40L, "b" to -20L, "c" to -20L), after.balances())
        assertEquals(40L, after.spent())
        assertEquals(20L, after.spent("b"))
    }

    @Test
    fun `shares that do not add up are refused`() {
        assertThrows(IllegalArgumentException::class.java) { SharedExpense("x", "X", 100, "a", mapOf("b" to 99)) }
        assertThrows(IllegalArgumentException::class.java) { SharedExpense("x", "X", 100, "a", emptyMap()) }
    }

    @Test
    fun `private limits and aliases are in nothing that is sent`() {
        val remote = decodeSpace(space.id, space.records())
        assertTrue(remote.local.budgets.isEmpty())
        val book = SharedBook("a", mapOf(space.id to space.save(dinner))).link("b", "c")
        assertEquals(space.save(dinner).balances().getValue("a"), book.balancesWith("c").values.sum())
        assertEquals(people, remote.members)
        assertEquals(
            people,
            book
                .unlink("b")
                .spaces
                .getValue("trip")
                .members,
        )
    }

    @Test
    fun `an edit made while a batch is away survives the answer, and nothing received is sent back`() {
        val saved = space.save(dinner)
        val away = saved.queue(saved.changesSince(space)).nextBatch()
        assertEquals(
            WriteMode.SET,
            away.local.outbox!!
                .changes
                .getValue("expense/d")
                .mode,
        )
        val edited = away.save(dinner.copy(title = "Supper"))
        val newer = edited.queue(edited.changesSince(away))
        val theirs = saved.save(dinner.copy(title = "Theirs")).records().getValue("expense/d")
        val header = saved.copy(name = "Renamed").records().getValue("space")
        val merged = newer.receive(answer(Received("expense/d", theirs, false), Received("space", header, true)))
        assertEquals("Supper", merged.expenses.getValue("d").title)
        assertEquals("Renamed", merged.name)
        assertEquals(setOf("expense/d"), merged.local.dirty)
        assertNull(merged.local.outbox)
        assertEquals(space.local.budgets, merged.local.budgets)
    }

    @Test
    fun `the name and who is who count only from an administrator`() {
        val header = space.copy(name = "Hijacked").records().getValue("space")
        val merge = Received("merge/b", "\"c\"", false)
        val after = space.receive(answer(Received("space", header, false), merge))
        assertEquals("Trip", after.name)
        assertTrue(after.merges.isEmpty())
    }

    @Test
    fun `a claim changes nothing until an administrator confirms it, and can be undone`() {
        val trip =
            space
                .copy(
                    members = people + ("phone" to "Bea"),
                    local = LocalState(linked = true, admin = false),
                ).save(dinner)
        val asked = trip.claim("phone", "b")
        assertEquals(trip.balances(), asked.resolved.balances())
        assertThrows(IllegalArgumentException::class.java) { asked.confirm("b", "phone") }
        val agreed = asked.local { copy(admin = true) }.confirm("b", "phone")
        assertEquals(-33L, agreed.resolved.balances().getValue("phone"))
        assertFalse("b" in agreed.resolved.members)
        assertTrue(agreed.claims.isEmpty())
        assertEquals(
            -33L,
            agreed
                .copy(merges = emptyMap())
                .resolved
                .balances()
                .getValue("b"),
        )
    }

    @Test
    fun `two phones write a charge that falls due once, and a deleted one stays deleted`() {
        val rule = SharedRule("rent", "Rent", 90, "a", equalShares(90, people.keys), Frequency.MONTHLY, "2026-01-31")
        val today = LocalDate.parse("2026-03-01")
        val here = space.copy(rules = mapOf("rent" to rule)).generate(today)
        val there = space.copy(rules = mapOf("rent" to rule)).generate(today)
        assertEquals(here.expenses, there.expenses)
        assertEquals(
            listOf("2026-01-31", "2026-02-28"),
            here.expenses.values
                .map { it.date }
                .sorted(),
        )
        assertEquals(here, here.generate(today))
        val one = here.expenses.values.first()
        val without = here.remove(one).let { it.queue(it.changesSince(here), here.recordIds()) }
        assertEquals(without.expenses, without.generate(today).expenses)
        val stopped = here.copy(rules = mapOf("rent" to rule.copy(end = "2026-03-01")))
        assertEquals(here.expenses, stopped.generate(today.plusYears(1)).expenses)
    }

    @Test
    fun `a charge a rule wrote never replaces what somebody made of it`() {
        val rule = SharedRule("rent", "Rent", 90, "a", equalShares(90, people.keys), Frequency.MONTHLY, "2026-01-31")
        val before = space.copy(rules = mapOf("rent" to rule))
        val after = before.generate(LocalDate.parse("2026-02-01"))
        val batch =
            after
                .queue(after.changesSince(before), before.recordIds())
                .nextBatch()
                .local.outbox!!
        assertEquals(
            WriteMode.NEW,
            batch.changes.values
                .single()
                .mode,
        )
        val changed =
            after.save(
                after.expenses.values
                    .single()
                    .copy(title = "Rent and water"),
            )
        val edit =
            changed
                .queue(changed.changesSince(after), after.recordIds())
                .nextBatch()
                .local.outbox!!
        assertEquals(
            WriteMode.SET,
            edit.changes.values
                .single()
                .mode,
        )
    }

    @Test
    fun `a deletion arriving before a generated charge is sent wins even on retry`() {
        val rent = dinner.copy(id = "rule:rent")
        val saved = space.save(rent)
        val queued = saved.queue(saved.changesSince(space), space.recordIds())
        val deletion = Received(EXPENSE + rent.id, DELETED, false)
        val received = queued.receive(answer(deletion))
        assertTrue(received.expenses.isEmpty())
        assertFalse(received.pending)
        assertTrue(rent.id in received.local.removed)

        val retry = queued.nextBatch().receive(answer(deletion, accepted = false))
        assertTrue(retry.pending)
        assertTrue(retry.receive(answer()).expenses.isEmpty())
    }

    @Test
    fun `the same category made on two phones is one`() {
        val (here, one) = space.withCategory("Food ")
        val (_, other) = space.withCategory("food")
        assertEquals(one, other)
        assertEquals(one, here.withCategory("FOOD").second)
        assertEquals(one, here.withCategory(one).second)
    }

    @Test
    fun `news is what somebody else did, once, and only where it was asked for`() {
        val before = SharedBook("a", mapOf("trip" to space))
        val mine = dinner.copy(id = "m", by = "a")
        val theirs = dinner.copy(id = "t", by = "b")
        val after = before.copy(spaces = mapOf("trip" to space.save(mine).save(theirs)))
        assertEquals(listOf("t"), newsBetween(before, after).map { it.id })
        val muted = space.save(theirs).local { copy(alerts = emptySet()) }
        assertTrue(newsBetween(before, before.copy(spaces = mapOf("trip" to muted))).isEmpty())
        assertTrue(newsBetween(SharedBook("a"), after).isEmpty())
    }

    @Test
    fun `a spreadsheet gets every row and no formula`() {
        val csv =
            space
                .save(dinner.copy(title = "=HYPERLINK(\"x\"), cheap"))
                .save(HouseEntry(HouseKind.OPEN, "j", 5_000, "2026-01-01", "Joint"))
                .csv()
                .trim()
                .split("\r\n")
        assertEquals(3, csv.size)
        assertTrue(csv.any { "\"'=HYPERLINK(\"\"x\"\"), cheap\"" in it && it.endsWith("0.34,0.33,0.33") })
    }
}
