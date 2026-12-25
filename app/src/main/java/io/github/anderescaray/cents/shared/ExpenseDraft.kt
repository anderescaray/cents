package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.ui.util.AmountEntry

/** What the form came back with. */
internal data class ExpenseDraft(
    val expense: SharedExpense,
    val booking: Booking = Booking.None,
    /** Set when it is to come round again, which makes it a rule rather than one charge. */
    val repeats: Frequency? = null,
    /** Whether to offer the same people next time in this space. Null leaves that as it was. */
    val remember: Boolean? = null,
)

/** Who takes part and for how much, as it is being typed. */
internal data class Split(
    val people: Set<String>,
    val exact: Boolean,
    val typed: Map<String, String>,
) {
    fun shares(total: Long): Map<String, Long> =
        when {
            people.isEmpty() -> emptyMap()
            exact -> people.associateWith { AmountEntry.toMinorUnits(typed[it].orEmpty()) }
            else -> equalShares(total, people)
        }
}
