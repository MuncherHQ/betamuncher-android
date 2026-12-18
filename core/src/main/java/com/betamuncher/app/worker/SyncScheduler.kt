package com.betamuncher.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.betamuncher.app.data.local.PreferenceDefaults
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class SyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {

    fun schedulePeriodicSync(intervalHours: Long = PreferenceDefaults.CHECK_INTERVAL_HOURS) {
        val request = PeriodicWorkRequestBuilder<BetaSyncWorker>(
            intervalHours,
            TimeUnit.HOURS,
            15,
            TimeUnit.MINUTES,
        )
            .setConstraints(backgroundConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /**
     * Checks full betas on the Watchlist between periodic syncs. Scheduled only while the list has
     * entries, so users who never use it pay no extra wakeups. Cancelled by [cancelPeriodicSync] too.
     */
    fun scheduleWatchedSync() {
        val request = PeriodicWorkRequestBuilder<WatchedBetaSyncWorker>(WATCHED_INTERVAL_HOURS, TimeUnit.HOURS)
            .setConstraints(backgroundConstraints())
            .setInputData(workDataOf(BetaSyncWorker.KEY_WATCHED_ONLY to true))
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WATCHED_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun cancelWatchedSync() {
        WorkManager.getInstance(context).cancelUniqueWork(WATCHED_WORK_NAME)
    }

    fun runImmediateSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<BetaSyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Stops all recurring checks, including the watched one. */
    fun cancelPeriodicSync() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        cancelWatchedSync()
    }

    private fun backgroundConstraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    companion object {
        // Retiring hourly work must wait for enrollment history and alerts to finish.
        internal val openingsMutex = Mutex()

        private const val WORK_NAME = "beta_sync"
        private const val IMMEDIATE_WORK_NAME = "beta_sync_immediate"
        private const val WATCHED_WORK_NAME = "beta_sync_watched"

        /** `BetaRepository.WATCHED_CACHE_MAX_AGE` must stay shorter than this. */
        private const val WATCHED_INTERVAL_HOURS = 1L
    }
}
