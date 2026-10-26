package com.betamuncher.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.remote.DeviceDataDeletionResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Erases everything this device has crowdsourced to the backend, then retires the device identity.
 *
 * This runs as WorkManager work rather than a fire-and-forget coroutine on purpose: the user is
 * most likely to turn crowdsourcing off in exactly the situations where the network is unavailable,
 * and a privacy promise that silently evaporates because the request failed once is worse than no
 * promise at all. The work is constrained to a connected network, retries with exponential backoff,
 * and survives process death and reboots.
 */
@HiltWorker
class DeviceDataDeletionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val backendSyncService: BackendSyncService,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = when (val result = backendSyncService.deleteDeviceData()) {
        // BackendSyncService rotates inside the same exclusion window as the deletion,
        // so an in-flight upload cannot restore data between erasure and identity retirement.
        is DeviceDataDeletionResult.Deleted -> Result.success()

        is DeviceDataDeletionResult.Failed ->
            if (result.retryable && runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                Result.failure()
            }
    }

    companion object {
        internal const val WORK_NAME = "device_data_deletion"

        /**
         * Generous on purpose: with 30s exponential backoff this keeps trying for well over a day,
         * which covers a phone that stays offline overnight.
         */
        internal const val MAX_ATTEMPTS = 10

        internal const val BACKOFF_SECONDS = 30L
    }
}

/**
 * Enqueues [DeviceDataDeletionWorker]. Injected rather than called statically so callers (and
 * their tests) do not have to reach for a real [WorkManager].
 */
class DeviceDataDeletionScheduler internal constructor(
    // Resolved on each use rather than at injection: WorkManager initialises on demand from the
    // Application's configuration, which is not ready while the Application is still being injected.
    private val workManager: () -> WorkManager,
) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({ WorkManager.getInstance(context) })

    fun requestDeletion() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DeviceDataDeletionWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                DeviceDataDeletionWorker.BACKOFF_SECONDS,
                TimeUnit.SECONDS,
            )
            .build()

        // KEEP: if a deletion is already queued or backing off, asking again must not restart its
        // backoff clock. The queued request reads the device identity when it runs, so a single
        // pending job always covers whatever has been shared up to that point.
        workManager().enqueueUniqueWork(
            DeviceDataDeletionWorker.WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }
}
