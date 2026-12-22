package io.github.anderescaray.cents.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.anderescaray.cents.data.local.dao.GroupDao
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.repository.GroupLimits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.Instant
import javax.inject.Inject

@Module
@InstallIn(SingletonComponent::class)
abstract class GroupLimitsModule {
    @Binds
    abstract fun limits(impl: LocalGroupLimits): GroupLimits
}

class LocalGroupLimits
    @Inject
    constructor(
        private val store: DataStore<Preferences>,
        private val groups: GroupDao,
    ) : GroupLimits {
        override fun observe(
            groupId: Long,
            currency: String,
        ): Flow<Map<Long?, Money>> =
            combine(store.data, groups.observeAll()) { prefs, all ->
                val group = all.find { it.id == groupId } ?: return@combine emptyMap<Long?, Money>()
                val prefix = prefix(groupId, group.createdAt, currency)
                prefs
                    .asMap()
                    .entries
                    .mapNotNull { (key, value) ->
                        if (key.name.startsWith(prefix) && value is Long) {
                            key.name.removePrefix(prefix).toLongOrNull() to Money(value, currency)
                        } else {
                            null
                        }
                    }.toMap()
            }.distinctUntilChanged()

        override suspend fun set(
            groupId: Long,
            categoryId: Long?,
            amount: Money,
        ) {
            require(!amount.isNegative)
            val group = groups.findById(groupId) ?: return
            val prefix = prefix(groupId, group.createdAt, amount.currency)
            val key = longPreferencesKey(prefix + (categoryId?.toString() ?: "all"))
            store.edit { if (amount.isZero) it.remove(key) else it[key] = amount.minorUnits }
        }

        private fun prefix(
            groupId: Long,
            createdAt: Instant,
            currency: String,
        ): String = "privateLimit.$groupId.${createdAt.toEpochMilli()}.$currency."
    }
