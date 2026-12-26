package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency

/** What the form came back with. */
internal data class ExpenseDraft(
    val expense: SharedExpense,
    val booking: Booking = Booking.None,
    /** Set when it is to come round again, which makes it a rule rather than one charge. */
    val repeats: Frequency? = null,
    /** Whether to offer the same people next time in this space. Null leaves that as it was. */
    val remember: Boolean? = null,
    /** The joint account it comes out of, instead of being shared out. */
    val joint: String? = null,
)
