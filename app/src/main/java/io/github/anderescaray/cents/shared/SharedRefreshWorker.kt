package io.github.anderescaray.cents.shared

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

private const val REFRESH_MINUTES = 60L
private const val PERIODIC = "cents-shared-refresh"
private const val FLUSH = "cents-shared-flush"
private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

/** Keep the local outbox alive across process death. Never put financial data in WorkManager. */
class SharedRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun sharedRefreshStore(): SharedStore
    }

    override suspend fun doWork(): Result {
        val store =
            EntryPointAccessors
                .fromApplication(
                    applicationContext,
                    Dependencies::class.java,
                ).sharedRefreshStore()
        if (!store.configured) return Result.success()
        var retry = false
        for (space in store.data
            .first()
            .spaces.values
            .filter { it.linked }) {
            try {
                store.refresh(space.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed room must not starve other rooms. The local outbox survives retries.
                retry = true
            }
        }
        return if (retry) Result.retry() else Result.success()
    }
}

internal suspend fun scheduleSharedWork(
    context: Context,
    store: SharedStore,
) {
    if (!store.configured) return
    val manager = WorkManager.getInstance(context)
    store.data
        .map { book ->
            val linked = book.spaces.values.filter { it.linked }
            linked.isNotEmpty() to linked.any { it.dirty.isNotEmpty() }
        }.distinctUntilChanged()
        .collect { (active, dirty) ->
            if (active) {
                val periodic =
                    PeriodicWorkRequestBuilder<SharedRefreshWorker>(REFRESH_MINUTES, TimeUnit.MINUTES)
                        .setConstraints(online)
                        .build()
                manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
            } else {
                manager.cancelUniqueWork(PERIODIC)
            }
            if (dirty) {
                val request = OneTimeWorkRequestBuilder<SharedRefreshWorker>().setConstraints(online).build()
                manager.enqueueUniqueWork(FLUSH, ExistingWorkPolicy.KEEP, request)
            }
        }
}
