package io.github.anderescaray.cents.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SavingsPotTest {
    private val today = LocalDate.of(2026, 1, 1)
    private val trip = SavingsPot("a", "Travel", eur(2000), eur(50), emptyList()).adjust(today, eur(500))
    private val bills = SavingsPot("b", "Bills", null, null, emptyList()).adjust(today, eur(300))

    private fun eur(cents: Long) = Money(cents, "EUR")

    @Test
    fun `allocations and monthly reminders do not reduce the real balance`() {
        val summary = PotSummary(eur(1000), listOf(trip, bills))
        assertEquals(eur(1000), summary.balance)
        assertEquals(eur(200), summary.free)
        assertNull(summary.deficit)
        assertTrue(summary.canAdjust(trip, eur(200)))
        assertFalse(summary.canAdjust(trip, eur(201)))
    }

    @Test
    fun `overspending preserves reservations until manually released`() {
        val summary = PotSummary(eur(750), listOf(trip, bills))
        assertEquals(eur(50), summary.deficit)
        assertTrue(summary.canAdjust(trip, eur(-50)))
        assertFalse(summary.canAdjust(bills, eur(-301)))
        val adjusted = trip.adjust(today, eur(-50))
        assertEquals(eur(450), adjusted.reserved("EUR"))
        assertEquals(2, adjusted.changes.size)
        assertNull(summary.copy(pots = listOf(adjusted, bills)).deficit)
        assertEquals(eur(450), summary.copy(pots = listOf(bills)).free)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `currency mismatches are rejected`() {
        trip.adjust(today, Money(1, "USD"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `cannot release more than was reserved`() {
        bills.adjust(today, eur(-301))
    }
}
