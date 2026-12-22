package io.github.anderescaray.cents.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedBookTest {
    private val people = mapOf("a" to "A", "b" to "B", "c" to "C")
    private val space = Space("trip", "Trip", people, linked = true, personalBudget = 50000)
    private val dinner = SharedExpense("d", "Dinner", 100, "a", equalShares(100, people.keys))

    @Test
    fun remainderAndPartialSettlementBalanceExactly() {
        assertEquals(100L, dinner.shares.values.sum())
        val original = space.save(dinner)
        assertEquals(0L, original.balances().values.sum())
        val partial = original.save(original.payments().first().settle(10))
        assertEquals(original.payments().sumOf { it.cents } - 10L, partial.payments().sumOf { it.cents })
        val paid = partial.payments().fold(partial) { state, p -> state.save(p.settle(p.cents)) }
        assertTrue(paid.payments().isEmpty())
    }

    @Test
    fun personalBudgetAndAliasesStayPrivate() {
        val remote = decodeSpace(space.id, space.records())
        assertEquals(0L, remote.personalBudget)
        val local = SharedBook("a", mapOf(space.id to space.save(dinner))).link("b", "c")
        assertEquals(local.balancesWith("c").values.sum(), space.save(dinner).balances().getValue("a"))
        assertEquals(people, remote.members)
    }

    @Test
    fun concurrentLocalChangeSurvivesAcknowledgementWithoutEchoingRemoteChanges() {
        val saved = space.save(dinner).markChanges(space)
        val sent = saved.records().filterKeys { it in saved.dirty }
        val newer = saved.save(dinner.copy(title = "Updated")).markChanges(saved)
        val server = saved.copy(name = "Renamed").records()
        val merged = newer.mergeResponse(sent, server)
        assertEquals("Renamed", merged.name)
        assertEquals("Updated", merged.expenses.getValue("d").title)
        assertEquals(sent.keys, merged.dirty)
        assertEquals(space.personalBudget, merged.personalBudget)
        assertFalse(saved.mergeResponse(sent, server).dirty.isNotEmpty())
    }
}
