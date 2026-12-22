package io.github.anderescaray.cents.household

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class DuplicatesTest {
    private val open = HouseEntry(HouseKind.OPEN, "j", 100_000, "2026-03-01", "Joint", id = "open")

    private fun heard(
        id: String,
        by: String,
        source: String = "hash",
        at: Long = 0,
        category: String = "",
    ) = HouseEntry(
        HouseKind.EXPENSE,
        "j",
        8_000,
        "2026-03-02",
        id = id,
        by = by,
        source = source,
        capturedAt = at,
        category = category,
    )

    @Test
    fun `one notification on two phones is one purchase, and the filed one is kept`() {
        val house = Household(listOf(open, heard("1", "a"), heard("2", "b", at = 60_000, category = "food")))
        assertEquals(92_000L, house.balanceCents)
        assertEquals("food", house.ledger.last().category)
        assertEquals(1, house.combined.size)
        val apart = house.put(heard("2", "b", at = 60_000, category = "food").copy(distinct = true))
        assertEquals(84_000L, apart.balanceCents)
    }

    @Test
    fun `the same phone hearing it twice is two purchases`() {
        assertEquals(84_000L, Household(listOf(open, heard("1", "a"), heard("2", "a"))).balanceCents)
        assertEquals(84_000L, Household(listOf(open, heard("1", "a"), heard("2", "b", at = 3_600_000))).balanceCents)
    }

    @Test
    fun `what only looks alike is asked about, and nothing typed is ever combined`() {
        val other = Household(listOf(open, heard("1", "a"), heard("2", "b", source = "other", at = 60_000)))
        assertEquals(84_000L, other.balanceCents)
        assertEquals(1, other.suspects.size)
        val typed = Household(listOf(open, heard("1", "a"), heard("2", "b", source = "")))
        assertEquals(1, typed.suspects.size)
        val manual = Household(listOf(open, heard("1", "a", source = ""), heard("2", "b", source = "")))
        assertTrue(manual.suspects.isEmpty())
    }

    @Test
    fun `what was missed is told month by month, oldest first`() {
        val plan = HouseEntry(HouseKind.PLAN, "j", 500, "2026-01-05", memberId = "m")
        val paid = HouseEntry(HouseKind.DEPOSIT, "j", 700, "2026-02-01", memberId = "m")
        val missed = Household(listOf(open, plan, paid)).ledger.missed("m", YearMonth.parse("2026-03"))
        assertEquals(mapOf(YearMonth.parse("2026-02") to 300L, YearMonth.parse("2026-03") to 500L), missed)
    }

    @Test
    fun `a contribution falls due on its day, or on the last one of a shorter month`() {
        val plan = HouseEntry(HouseKind.PLAN, "j", 500, "2026-01-31", memberId = "m")
        val entries = listOf(open, plan)
        assertEquals(0L, entries.dueOn("m", LocalDate.parse("2026-02-27")))
        assertEquals(1_000L, entries.dueOn("m", LocalDate.parse("2026-02-28")))
        assertEquals(0L, entries.dueOn("somebody else", LocalDate.parse("2026-02-28")))
        val paid = HouseEntry(HouseKind.DEPOSIT, "j", 1_000, "2026-02-01", memberId = "m")
        assertEquals(0L, (entries + paid).dueOn("m", LocalDate.parse("2026-02-28")))
    }
}
