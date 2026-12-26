package io.github.anderescaray.cents.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Why an expense has one payer. A phone on an older version drops what it does not know and gives the
 * whole amount to [SharedExpense.payer], so a second payer added to this record would leave two phones
 * of one space with different balances. It takes a version every member's phone checks first.
 */
class SharedFormatTest {
    private val fromTheFuture =
        """{"id":"e","title":"Dinner","cents":10000,"payer":"a","date":"2026-09-01",""" +
            """"shares":{"a":5000,"b":5000},"paid":{"a":6000,"b":4000}}"""

    @Test
    fun `a field this version does not know changes the balance and is lost on the next edit`() {
        val read = bookJson.decodeFromString<SharedExpense>(fromTheFuture)
        val space = Space("s", "S", mapOf("a" to "A", "b" to "B")).save(read)
        // Two payers of 60 and 40 would leave B owing 10, not 50.
        assertEquals(-5_000L, space.balances()["b"])
        assertFalse("paid" in bookJson.encodeToString(read.copy(title = "Supper")))
    }
}
