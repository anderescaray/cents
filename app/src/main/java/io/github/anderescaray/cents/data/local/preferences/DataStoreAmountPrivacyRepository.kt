package io.github.anderescaray.cents.data.local.preferences

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import io.github.anderescaray.cents.domain.repository.AmountPrivacyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether displayed money figures are hidden, in DataStore.
 *
 * Defaults to `false` when never set or when the store cannot be read.
 */
@Singleton
class DataStoreAmountPrivacyRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : AmountPrivacyRepository {
        override fun observeHidden(): Flow<Boolean> =
            dataStore.data
                .catch { failure -> if (failure is IOException) emit(emptyPreferences()) else throw failure }
                .map { preferences -> preferences[HIDE_AMOUNTS] ?: false }
                .distinctUntilChanged()

        override suspend fun setHidden(hidden: Boolean) {
            try {
                dataStore.edit { it[HIDE_AMOUNTS] = hidden }
            } catch (failure: IOException) {
                Log.w(TAG, "the amount privacy setting could not be saved", failure)
            }
        }

        override suspend fun toggle() {
            try {
                dataStore.edit { preferences ->
                    preferences[HIDE_AMOUNTS] = !(preferences[HIDE_AMOUNTS] ?: false)
                }
            } catch (failure: IOException) {
                Log.w(TAG, "the amount privacy setting could not be toggled", failure)
            }
        }

        private companion object {
            const val TAG = "AmountPrivacy"
            val HIDE_AMOUNTS = booleanPreferencesKey("hideAmounts")
        }
    }
