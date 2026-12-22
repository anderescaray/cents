package io.github.anderescaray.cents.domain.repository

import io.github.anderescaray.cents.domain.model.Money
import kotlinx.coroutines.flow.Flow

/** A private cap over the whole life of a movement group. Null category covers all spending. */
interface GroupLimits {
    fun observe(
        groupId: Long,
        currency: String,
    ): Flow<Map<Long?, Money>>

    suspend fun set(
        groupId: Long,
        categoryId: Long?,
        amount: Money,
    )
}
