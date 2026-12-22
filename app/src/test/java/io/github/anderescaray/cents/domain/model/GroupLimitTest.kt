package io.github.anderescaray.cents.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupLimitTest {
    private val category = Category(1, "Meals", CategoryKind.EXPENSE, 0, null, false, 0)
    private val total = Money(5000, "EUR")
    private val meals = Money(1100, "EUR")
    private val cap = Money(3000, "EUR")
    private val slices = listOf(CategorySpending(category.id, category.name, null, meals, 1, 0.22f))

    @Test
    fun `the whole group includes uncategorized spending but a category only counts its share`() {
        assertEquals(total, GroupLimit(null, cap).spent(total, slices))
        assertEquals(meals, GroupLimit(category, cap).spent(total, slices))
    }

    @Test
    fun `a newly budgeted category with no expenses starts at zero`() {
        assertEquals(Money.zero("EUR"), GroupLimit(category, cap).spent(total, emptyList()))
    }
}
