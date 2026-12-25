package io.github.anderescaray.cents.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * Whether displayed money figures are masked on screen: kept in local preferences so the choice
 * persists across launches without touching any stored financial data.
 */
interface AmountPrivacyRepository {
    fun observeHidden(): Flow<Boolean>

    suspend fun setHidden(hidden: Boolean)

    suspend fun toggle()
}
