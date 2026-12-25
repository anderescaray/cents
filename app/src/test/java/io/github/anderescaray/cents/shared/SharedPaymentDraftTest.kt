package io.github.anderescaray.cents.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SharedPaymentDraftTest {
    private val draft = PaymentDraft("rome/laura/me", 4_000L)

    @Test
    fun `part of what is pending is a payment and nothing is not`() {
        draft.type("15.5", 4_000L)
        assertNull(draft.block(4_000L))
        assertEquals(1_550L, draft.cents)

        draft.type("", 4_000L)
        assertEquals(PaymentBlock.NO_AMOUNT, draft.block(4_000L))
    }

    @Test
    fun `more than is pending waits for the owner and never goes with a movement`() {
        draft.type("60", 4_000L)
        assertEquals(PaymentBlock.EXCESS, draft.block(4_000L))

        draft.keepExcess = true
        assertNull(draft.block(4_000L))

        draft.booking = Booking.Record(1L)
        assertEquals(PaymentBlock.EXCESS_BOOKED, draft.block(4_000L))
    }

    @Test
    fun `lowering the amount takes the new debt back`() {
        draft.type("60", 4_000L)
        draft.keepExcess = true
        draft.type("30", 4_000L)

        assertFalse(draft.keepExcess)
    }

    @Test
    fun `a movement for more than is pending is neither trimmed nor an excess`() {
        assertNull(draft.block(4_000L, linked = 4_000L))
        draft.keepExcess = true
        assertEquals(PaymentBlock.TOO_SMALL, draft.block(4_000L, linked = 5_000L))
    }

    @Test
    fun `what changed since it was looked at stops it until it is looked at again`() {
        assertEquals(PaymentBlock.CHANGED, draft.block(6_000L))
        draft.accept(6_000L)
        assertNull(draft.block(6_000L))
        assertEquals(PaymentBlock.GONE, draft.block(null))
        assertEquals(PaymentBlock.CHOOSE, PaymentDraft(null, 0L).block(null))
    }
}
