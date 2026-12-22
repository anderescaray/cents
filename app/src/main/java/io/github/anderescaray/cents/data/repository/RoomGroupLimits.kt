package io.github.anderescaray.cents.data.repository

import io.github.anderescaray.cents.data.local.dao.GroupDao
import io.github.anderescaray.cents.data.local.entity.GroupLimitEntity
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.repository.GroupLimits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RoomGroupLimits
    @Inject
    constructor(
        private val groups: GroupDao,
    ) : GroupLimits {
        override fun observe(
            groupId: Long,
            currency: String,
        ): Flow<Map<Long?, Money>> =
            groups.observeLimits(groupId, currency).map { rows ->
                rows.associate { it.categoryId to Money(it.amountMinor, it.currency) }
            }

        override suspend fun set(
            groupId: Long,
            categoryId: Long?,
            amount: Money,
        ) {
            require(!amount.isNegative)
            groups.setLimit(
                GroupLimitEntity(
                    groupId = groupId,
                    categoryId = categoryId,
                    amountMinor = amount.minorUnits,
                    currency = amount.currency,
                ),
            )
        }
    }
