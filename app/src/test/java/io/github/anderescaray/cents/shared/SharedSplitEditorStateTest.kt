package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SharedSplitEditorStateTest {
    private val four = SplitDraft(setOf("me", "ana", "luis", "bea"))
    private val three = SplitDraft(setOf("a", "b", "c"))

    @Test
    fun `a movement picked for one amount or day is let go with another`() {
        val picked = EditorState("e", "me", "2026-09-10", SplitDraft(setOf("me")), amount = "20", movementId = 7L)
        assertEquals(Booking.Existing(7L), picked.costing("20").booking)
        assertEquals(Booking.None, picked.costing("25").booking)
        assertEquals(Booking.None, picked.on(LocalDate.parse("2026-09-11")).booking)
    }

    @Test
    fun `120 between four is 30 each`() {
        assertNull(four.problem(12_000L))
        assertEquals(four.people.associateWith { 3_000L }, four.shares(12_000L))
    }

    @Test
    fun `nothing to share and nobody to share it are different problems`() {
        assertEquals(SplitProblem.NoTotal, four.problem(0L))
        assertEquals(emptyMap<String, Long>(), four.shares(0L))
        assertEquals(SplitProblem.Nobody, four.copy(people = emptySet()).problem(100L))
    }

    @Test
    fun `an untouched way of splitting follows whoever comes or goes`() {
        val amounts = three.by(SplitMode.AMOUNTS)
        assertEquals(mapOf("a" to "33.34", "b" to "33.33", "c" to "33.33"), amounts.values(10_000L))
        assertEquals(mapOf("a" to "50", "b" to "50"), amounts.toggle("c").values(10_000L))
        assertNull(amounts.toggle("c").problem(10_000L))
    }

    @Test
    fun `what is missing or too much is said to the cent`() {
        val typed = three.by(SplitMode.AMOUNTS).type("a", "30.34", 10_000L)
        assertEquals(SplitProblem.Rest(300L, SplitMode.AMOUNTS, over = false), typed.problem(10_000L))
        assertEquals(SplitProblem.Rest(700L, SplitMode.AMOUNTS, over = true), typed.problem(9_000L))
    }

    @Test
    fun `the rest goes whole to one person, and only comes off somebody who has it`() {
        val typed = three.by(SplitMode.AMOUNTS).type("a", "30.34", 10_000L)
        val given = typed.giveRest("b", 10_000L)
        assertNull(given.problem(10_000L))
        assertEquals(mapOf("a" to 3_034L, "b" to 3_633L, "c" to 3_333L), given.shares(10_000L))

        val over = typed.type("b", "1", 10_000L).type("c", "90", 10_000L)
        assertEquals(setOf("c"), over.takers(9_000L))
    }

    @Test
    fun `percentages and weights are kept as cents that add up`() {
        val percent = three.by(SplitMode.PERCENT)
        assertNull(percent.problem(10_001L))
        assertEquals(10_001L, percent.shares(10_001L).values.sum())

        val half = percent.type("a", "50", 100L).type("b", "25", 100L).type("c", "25", 100L)
        assertEquals(1_001L, half.shares(1_001L).values.sum())
        assertEquals(mapOf("a" to 500L, "b" to 250L, "c" to 250L), half.shares(1_000L))

        val weights = three.by(SplitMode.WEIGHTS).type("a", "2", 1_000L)
        assertEquals(mapOf("a" to 500L, "b" to 250L, "c" to 250L), weights.shares(1_000L))
    }

    @Test
    fun `percentages that do not come to 100 say so and share nothing`() {
        val typed = three.by(SplitMode.PERCENT).type("a", "30.34", 100L)
        assertEquals(SplitProblem.Rest(300L, SplitMode.PERCENT, over = false), typed.problem(100L))
        assertTrue(typed.shares(100L).isEmpty())
        assertNull(typed.giveRest("c", 100L).problem(100L))
        assertEquals(SplitProblem.Percent("a"), typed.type("a", "150", 100L).problem(100L))
    }

    @Test
    fun `a weight goes from 1 to 999`() {
        val weights = three.by(SplitMode.WEIGHTS)
        assertEquals(SplitProblem.Weight("b"), weights.type("b", "0", 100L).problem(100L))
        assertEquals(SplitProblem.Weight("b"), weights.type("b", "", 100L).problem(100L))
        assertNull(weights.type("b", "9999", 100L).problem(100L))
        assertEquals("999", weights.type("b", "9999", 100L).values(100L)["b"])
    }

    @Test
    fun `nothing for somebody has to be typed on purpose`() {
        val two = SplitDraft(setOf("a", "b")).by(SplitMode.AMOUNTS).type("a", "10", 1_000L)
        assertEquals(SplitProblem.Blank("b"), two.type("b", "", 1_000L).problem(1_000L))
        assertEquals(mapOf("a" to 1_000L, "b" to 0L), two.type("b", "0", 1_000L).shares(1_000L))
        assertEquals(setOf("a"), two.toggle("b").shares(1_000L).keys)
    }

    @Test
    fun `going to another way of splitting and back keeps what was typed`() {
        val typed = three.by(SplitMode.AMOUNTS).type("a", "50", 10_000L).type("b", "25", 10_000L)
        val away = typed.by(SplitMode.PERCENT).type("a", "10", 10_000L).by(SplitMode.EQUAL)
        assertEquals(SplitMode.PERCENT, away.custom)
        assertEquals(typed.values(10_000L), away.by(SplitMode.AMOUNTS).values(10_000L))
        assertEquals("10", away.by(SplitMode.PERCENT).values(10_000L)["a"])
    }

    @Test
    fun `an expense opens again as amounts, unless it was split equally`() {
        val equal = expense(mapOf("a" to 50L, "b" to 50L))
        assertEquals(SplitMode.EQUAL, SplitDraft.of(equal).mode)
        val exact = SplitDraft.of(expense(mapOf("a" to 100L, "b" to 0L)))
        assertEquals(SplitMode.AMOUNTS, exact.mode)
        assertEquals(mapOf("a" to 100L, "b" to 0L), exact.shares(100L))
        assertEquals(SplitProblem.Rest(50L, SplitMode.AMOUNTS, over = false), exact.problem(150L))
    }

    @Test
    fun `a charge that repeats turns percentages into amounts`() {
        val state = state(three.by(SplitMode.PERCENT)).copy(amount = "100")
        val repeating = state.repeating(Frequency.MONTHLY)
        assertEquals(SplitMode.AMOUNTS, repeating.split.mode)
        assertEquals(state.split.shares(10_000L), repeating.split.shares(10_000L))
    }

    @Test
    fun `a space starts with everybody, or whoever was remembered and is still there`() {
        val trip = Space("t", "Trip", mapOf("me" to "Me", "a" to "Ana", "b" to "Bea"))
        val today = LocalDate.of(2026, 9, 20)
        assertEquals(trip.members.keys, trip.newEditor("me", today, null).split.people)
        assertEquals(setOf("me", "a"), trip.newEditor("me", today, setOf("me", "a", "gone")).split.people)
        assertEquals(trip.members.keys, trip.newEditor("me", today, setOf("gone")).split.people)
        val direct = trip.copy(local = LocalState(direct = true, owner = "me"))
        assertEquals(setOf("me"), direct.newEditor("me", today, null).split.people)
    }

    @Test
    fun `outside a space somebody else has to be in it, and it needs no name`() {
        val alone = state(SplitDraft(setOf("me"))).copy(amount = "10")
        assertEquals(SplitProblem.NoOthers, alone.problem("me", direct = true))
        assertEquals(SplitProblem.NoTitle, alone.problem("me", direct = false))
        assertNull(alone.copy(title = "Gift").problem("me", direct = false))
        assertNull(alone.copy(split = SplitDraft(setOf("me", "a"))).problem("me", direct = true))
    }

    private fun state(split: SplitDraft) = EditorState("id", "me", "2026-09-20", split)

    private fun expense(shares: Map<String, Long>) = SharedExpense("e", "Dinner", 100L, "a", shares)
}
