package io.github.anderescaray.cents.shared

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SharedDetailFilterTest {
    private val space =
        Space(
            "rome",
            "Roma",
            mapOf(ME to "Ander", "lucia" to "Lucía", "pablo" to "Pablo"),
            expenses =
                listOf(
                    SharedExpense(
                        "a",
                        "Café",
                        1_000,
                        ME,
                        mapOf(ME to 500L, "lucia" to 500L),
                        "food",
                        date = "2026-09-10",
                    ),
                    SharedExpense("b", "Museo", 4_000, "pablo", mapOf(ME to 4_000L), date = "2026-09-12"),
                    SharedExpense("c", "Museo", 600, "pablo", mapOf(ME to 600L), date = "2026-09-13", refund = true),
                    SharedExpense(
                        "d",
                        "Pago",
                        2_000,
                        ME,
                        mapOf("lucia" to 2_000L),
                        date = "2026-09-14",
                        settlement = true,
                    ),
                ).associateBy { it.id },
        )

    private fun ids(filter: ExpenseFilter) = space.filtered(filter).map { it.id }

    @Test
    fun `everything is there until something is asked for, newest first`() {
        assertFalse(ExpenseFilter().active)
        assertEquals(listOf("d", "c", "b", "a"), ids(ExpenseFilter()))
    }

    @Test
    fun `a search forgives accents and capitals both ways`() {
        assertEquals(listOf("a"), ids(ExpenseFilter(query = "cafe")))
        assertEquals(listOf("a"), ids(ExpenseFilter(query = " CAFÉ ")))
        assertEquals("a payment is found by either name", listOf("d"), ids(ExpenseFilter(query = "lucia")))
        assertEquals("but not by a title nobody sees", emptyList<String>(), ids(ExpenseFilter(query = "pago")))
    }

    @Test
    fun `each choice narrows, and together they narrow more`() {
        assertEquals(listOf("c", "b"), ids(ExpenseFilter(payer = "pablo")))
        assertEquals(listOf("d", "a"), ids(ExpenseFilter(participant = "lucia")))
        assertEquals(listOf("b"), ids(ExpenseFilter(payer = "pablo", type = RecordType.EXPENSE)))
        assertEquals("a payment has no category to lack", listOf("c", "b"), ids(ExpenseFilter(category = "")))
    }

    @Test
    fun `both days are inside and count as one choice`() {
        val dates = ExpenseFilter(from = LocalDate.of(2026, 9, 12), to = LocalDate.of(2026, 9, 13))
        assertEquals(listOf("c", "b"), ids(dates))
        assertEquals(1, dates.chosen)
    }

    @Test
    fun `a subtotal is what was bought, less what came back, and never a payment`() {
        assertEquals(4_400L, space.filtered(ExpenseFilter()).bought())
        assertEquals(3_400L, space.filtered(ExpenseFilter(payer = "pablo")).bought())
        assertEquals(0L, space.filtered(ExpenseFilter(type = RecordType.PAYMENT)).bought())
    }

    @Test
    fun `a filter comes back as it was left`() {
        val filter =
            ExpenseFilter("", "caf", "lucia", ME, RecordType.REFUND, LocalDate.of(2026, 1, 2), LocalDate.of(2026, 3, 4))
        listOf(filter, ExpenseFilter()).forEach { each ->
            val saved = with(ExpenseFilterSaver) { SaverScope { true }.save(each) }
            assertEquals(each, ExpenseFilterSaver.restore(requireNotNull(saved)))
        }
        assertTrue(filter.active)
    }

    private companion object {
        const val ME = "me"
    }
}
