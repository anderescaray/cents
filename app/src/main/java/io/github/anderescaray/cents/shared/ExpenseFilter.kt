package io.github.anderescaray.cents.shared

/** What the list of a space is narrowed to. It never changes a balance. */
internal data class ExpenseFilter(
    /** The id of a category of the space, blank for what has none, null for any. */
    val category: String? = null,
)
