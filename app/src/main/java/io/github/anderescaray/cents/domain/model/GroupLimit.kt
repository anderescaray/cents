package io.github.anderescaray.cents.domain.model

data class GroupLimit(
    val category: Category?,
    val amount: Money?,
) {
    fun spent(
        total: Money,
        slices: List<CategorySpending>,
    ): Money {
        val id = category?.id ?: return total
        return slices.find { it.categoryId == id }?.total ?: Money.zero(total.currency)
    }
}
