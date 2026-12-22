package io.github.anderescaray.cents.ui.feature.transactionform

import io.github.anderescaray.cents.domain.model.CategoryAllocation
import io.github.anderescaray.cents.domain.model.covers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategorySplitTest {
    @Test
    fun `the last category gets the remaining cents`() {
        val form = TransactionFormUiState(amountInput = "100", splitInputs = mapOf(1L to "80.01", 2L to ""))
        assertEquals(listOf(CategoryAllocation(1, 8001), CategoryAllocation(2, 1999)), form.allocations())
        assertTrue(form.allocations().covers(1, 10_000))
        assertFalse(form.copy(amountInput = "80.01").allocations().covers(1, 8001))
    }

    @Test
    fun `repeated categories and totals that overflow are rejected`() {
        val part = CategoryAllocation(1, 1)
        assertFalse(listOf(part, part).covers(1, 2))
        val large = CategoryAllocation(2, Long.MAX_VALUE)
        val invalid = listOf(part, large, large.copy(categoryId = 3), part.copy(categoryId = 4, amountMinor = 2))
        assertFalse(invalid.covers(1, 1))
    }
}
