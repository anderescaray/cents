package io.github.anderescaray.cents.domain.model

/** An ordered share of a transaction, always in its currency. */
data class CategoryAllocation(
    val categoryId: Long,
    val amountMinor: Long,
)

internal fun List<CategoryAllocation>.covers(
    primary: Long?,
    total: Long,
): Boolean {
    if (isEmpty()) return true
    if (size < 2 || first().categoryId != primary || distinctBy { it.categoryId }.size != size) return false
    var remainder = total
    for (part in this) {
        if (part.amountMinor <= 0 || part.amountMinor > remainder) return false
        remainder -= part.amountMinor
    }
    return remainder == 0L
}
