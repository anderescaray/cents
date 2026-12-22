package io.github.anderescaray.cents.domain.repository

import io.github.anderescaray.cents.domain.model.SavingsPot
import kotlinx.coroutines.flow.Flow

interface PotRepository {
    fun observe(accountId: Long): Flow<List<SavingsPot>>

    /** Reject stale forms instead of silently undoing a later reservation. */
    suspend fun replace(
        accountId: Long,
        before: SavingsPot?,
        after: SavingsPot?,
    ): Boolean

    suspend fun reminders(): List<SavingsPot>
}
