package io.github.anderescaray.cents.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.anderescaray.cents.data.local.preferences.DataStoreAmountPrivacyRepository
import io.github.anderescaray.cents.data.local.preferences.DataStoreCaptureSettingsRepository
import io.github.anderescaray.cents.data.local.preferences.DataStoreChartScaleRepository
import io.github.anderescaray.cents.data.local.preferences.DataStoreEntryDefaultsRepository
import io.github.anderescaray.cents.data.local.preferences.DataStoreInvestmentReminderRepository
import io.github.anderescaray.cents.data.local.preferences.DataStoreMoneyFiguresRepository
import io.github.anderescaray.cents.data.local.preferences.DataStoreReportLayoutRepository
import io.github.anderescaray.cents.domain.repository.AmountPrivacyRepository
import io.github.anderescaray.cents.domain.repository.CaptureSettingsRepository
import io.github.anderescaray.cents.domain.repository.ChartScaleRepository
import io.github.anderescaray.cents.domain.repository.EntryDefaultsRepository
import io.github.anderescaray.cents.domain.repository.InvestmentReminderRepository
import io.github.anderescaray.cents.domain.repository.MoneyFiguresRepository
import io.github.anderescaray.cents.domain.repository.ReportLayoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * Preferences, kept apart from `RepositoryModule` because none of this goes near Room — and
 * because a module per storage mechanism is one fewer file two branches both have to edit.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class PreferencesModule {
    @Binds
    abstract fun bindReportLayoutRepository(impl: DataStoreReportLayoutRepository): ReportLayoutRepository

    @Binds
    abstract fun bindCaptureSettingsRepository(impl: DataStoreCaptureSettingsRepository): CaptureSettingsRepository

    @Binds
    abstract fun bindEntryDefaultsRepository(impl: DataStoreEntryDefaultsRepository): EntryDefaultsRepository

    @Binds
    abstract fun bindMoneyFiguresRepository(impl: DataStoreMoneyFiguresRepository): MoneyFiguresRepository

    @Binds
    abstract fun bindChartScaleRepository(impl: DataStoreChartScaleRepository): ChartScaleRepository

    @Binds
    abstract fun bindInvestmentReminderRepository(
        impl: DataStoreInvestmentReminderRepository,
    ): InvestmentReminderRepository

    @Binds
    abstract fun bindAmountPrivacyRepository(impl: DataStoreAmountPrivacyRepository): AmountPrivacyRepository

    companion object {
        private const val PREFERENCES_NAME = "cents.preferences"

        /**
         * One store for the whole app. Its own scope on the IO dispatcher, not the caller's:
         * a write started by a screen that then goes away must still finish, since a dropped
         * write here is a bubble that jumps back where it was.
         */
        @Provides
        @Singleton
        fun providePreferences(
            @ApplicationContext context: Context,
        ): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                // A file killed mid-write, or restored from a backup of another shape, is
                // started again rather than thrown from — the screen it would otherwise take
                // down with it is the one the app opens on.
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { context.preferencesDataStoreFile(PREFERENCES_NAME) },
            )
    }
}
