package io.github.anderescaray.cents.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import kotlin.random.Random

class SharedSplitMathTest {
    private fun refused(block: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { block() }
    }

    @Test
    fun `weights and percentages give the parts they say`() {
        assertEquals(
            mapOf("a" to 500L, "b" to 250L, "c" to 250L),
            weightedShares(
                1_000,
                mapOf(
                    "a" to 2,
                    "b" to 1,
                    "c" to 1,
                ),
            ),
        )
        assertEquals(
            mapOf("a" to 333L, "b" to 333L, "c" to 334L),
            percentShares(1_000, mapOf("a" to 3_333, "b" to 3_333, "c" to 3_334)),
        )
    }

    @Test
    fun `one cent among three goes to the first id, whatever order they come in`() {
        val expected = mapOf("a" to 1L, "b" to 0L, "c" to 0L)
        assertEquals(expected, weightedShares(1, mapOf("c" to 1, "b" to 1, "a" to 1)))
        assertEquals(expected, percentShares(1, evenPoints(setOf("c", "b", "a"))))
        assertEquals(mapOf("a" to 0L, "b" to 1L), weightedShares(1, mapOf("a" to 1, "b" to 2)))
    }

    @Test
    fun `nobody at zero per cent is given an odd cent`() {
        assertEquals(
            mapOf("a" to 0L, "b" to 1L, "c" to 0L),
            percentShares(1, mapOf("a" to 0, "b" to 5_000, "c" to 5_000)),
        )
    }

    @Test
    fun `what does not come to a whole, or counts for nothing, is refused`() {
        refused { percentShares(100, mapOf("a" to 9_999)) }
        refused { percentShares(100, mapOf("a" to 10_001)) }
        refused { percentShares(100, mapOf("a" to -1, "b" to 10_001)) }
        refused { percentShares(100, emptyMap()) }
        // Added up as an Int, these wrap round to exactly 10,000.
        refused { percentShares(100, mapOf("a" to Int.MAX_VALUE, "b" to Int.MAX_VALUE, "c" to 10_002)) }
        refused { percentShares(-1, mapOf("a" to 10_000)) }
        refused { weightedShares(100, mapOf("a" to 0, "b" to 1)) }
        refused { weightedShares(100, mapOf("a" to 1_000)) }
        refused { weightedShares(100, emptyMap()) }
        refused { weightedShares(-1, mapOf("a" to 1)) }
    }

    @Test
    fun `any split adds up, stays within a cent of exact, and gives the odd cents to who lost most`() {
        val random = Random(20_261_225)
        repeat(2_000) {
            val ids = (1..random.nextInt(1, 12)).map { "p$it" }
            val cents = if (it % 2 == 0) random.nextLong(0, 5_000) else random.nextLong(Long.MAX_VALUE / 2)
            val weights = ids.associateWith { random.nextInt(1, 1_000) }
            check(cents, weights, weightedShares(cents, weights))
            val points = randomPoints(ids, random)
            check(cents, points, percentShares(cents, points))
        }
    }

    private fun randomPoints(
        ids: List<String>,
        random: Random,
    ): Map<String, Int> {
        val cuts = List(ids.size - 1) { random.nextInt(0, WHOLE_POINTS + 1) }.sorted()
        val edges = listOf(0) + cuts + WHOLE_POINTS
        return ids.withIndex().associate { (index, id) -> id to edges[index + 1] - edges[index] }
    }

    private fun check(
        cents: Long,
        parts: Map<String, Int>,
        shares: Map<String, Long>,
    ) {
        assertEquals(parts.keys, shares.keys)
        assertEquals(cents, shares.values.fold(0L, Math::addExact))
        val total = parts.values.sumOf { it.toLong() }.toBigInteger()
        val exact = parts.mapValues { cents.toBigInteger().times(it.value.toBigInteger()).divideAndRemainder(total) }
        val (up, down) =
            shares.keys.partition { id ->
                val extra = shares.getValue(id) - exact.getValue(id)[0].toLong()
                assertTrue(extra in 0L..1L)
                extra == 1L
            }
        val order = compareByDescending<String> { exact.getValue(it)[1] }.thenBy { it }
        up.forEach { winner ->
            assertTrue(exact.getValue(winner)[1] > BigInteger.ZERO)
            down.forEach { assertTrue(order.compare(winner, it) < 0) }
        }
    }

    @Test
    fun `an even split is even weights, and the largest amount does not wrap`() {
        val people = setOf("a", "b", "c")
        listOf(0L, 1L, 100L, Long.MAX_VALUE / 2, Long.MAX_VALUE).forEach { cents ->
            assertEquals(equalShares(cents, people), weightedShares(cents, people.associateWith { 999 }))
        }
    }

    @Test
    fun `even percentages come to a whole for any number of people`() {
        assertEquals(mapOf("a" to 3_334, "b" to 3_333, "c" to 3_333), evenPoints(setOf("b", "c", "a")))
        (1..40).forEach { n ->
            assertEquals(WHOLE_POINTS, evenPoints((1..n).mapTo(mutableSetOf()) { "$it" }).values.sum())
        }
        refused { evenPoints(emptySet()) }
    }

    @Test
    fun `the extra cent is where the even split puts it`() {
        val people = setOf("c", "a", "b")
        assertEquals(setOf("a"), extraCent(1_000, people))
        assertEquals(setOf("a", "b"), extraCent(1_001, people))
        assertEquals(emptySet<String>(), extraCent(999, people))
        (0L..20L).forEach { cents ->
            val carried = equalShares(cents, people).filterValues { it > cents / people.size }.keys
            assertEquals(carried, extraCent(cents, people))
        }
    }

    @Test
    fun `a percentage is read with either separator`() {
        val read =
            mapOf(
                "0" to 0,
                "50" to 5_000,
                "33.33" to 3_333,
                "33,3" to 3_330,
                "0,05" to 5,
                " 100,00 " to 10_000,
                "33," to 3_300,
                ",5" to 50,
            )
        read.forEach { (typed, points) -> assertEquals(typed, points, parsePercent(typed)) }
        listOf("", " ", ",", "100,01", "101", "-1", "1e1", "3,333", "1,2,3", "1000", "50%", "NaN", "٥٠")
            .forEach { assertNull(it, parsePercent(it)) }
    }

    @Test
    fun `a percentage is written without trailing zeros, and reads back the same`() {
        assertEquals("50", formatPercent(5_000, ','))
        assertEquals("33,5", formatPercent(3_350, ','))
        assertEquals("33.33", formatPercent(3_333, '.'))
        assertEquals("0,05", formatPercent(5, ','))
        assertEquals("0", formatPercent(0, ','))
        assertEquals("100", formatPercent(10_000, ','))
        (0..WHOLE_POINTS).forEach { assertEquals(it, parsePercent(formatPercent(it, ','))) }
        refused { formatPercent(-1, ',') }
    }
}
