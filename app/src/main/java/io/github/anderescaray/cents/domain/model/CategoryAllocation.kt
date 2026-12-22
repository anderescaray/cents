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
    var remainder = total
    return isEmpty() || (
        size >= 2 && first().categoryId == primary && distinctBy { it.categoryId }.size == size &&
            all { part ->
                val valid = part.amountMinor in 1..remainder
                if (valid) remainder -= part.amountMinor
                valid
            } && remainder == 0L
    )
}
