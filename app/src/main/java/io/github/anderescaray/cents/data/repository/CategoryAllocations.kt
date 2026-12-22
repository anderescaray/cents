package io.github.anderescaray.cents.data.repository

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.entity.AllocationEntity
import io.github.anderescaray.cents.domain.model.CategoryAllocation
import io.github.anderescaray.cents.domain.model.covers

internal fun AllocationEntity.toDomain() = CategoryAllocation(categoryId, amountMinor)

/** Must run in the same Room transaction as the parent write, including during restore. */
internal suspend fun CentsDatabase.writeAllocations(
    id: Long,
    parts: List<CategoryAllocation>,
) {
    if (parts.isEmpty()) return
    val transaction = requireNotNull(transactionDao().findById(id))
    require(transaction.tradeId == null && transaction.transferId == null)
    require(parts.covers(transaction.categoryId, transaction.amountMinor))
    val rows =
        parts.mapIndexed { index, part ->
            require(categoryDao().findById(part.categoryId)?.kind?.name == transaction.kind.name)
            AllocationEntity(id, index, part.categoryId, part.amountMinor)
        }
    transactionDao().insertAllocations(rows)
}
