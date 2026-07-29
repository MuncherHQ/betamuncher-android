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
import com.betamuncher.app.data.remote.DeviceIdStore
import com.betamuncher.app.data.remote.SyncSigningKeyStore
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
    private val deviceIdStore: DeviceIdStore,
    private val syncSigningKeyStore: SyncSigningKeyStore,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result =
        when (val result = backendSyncService.deleteDeviceData()) {
            is DeviceDataDeletionResult.Deleted -> {
                // Only now — the delete is signed with the *current* identity, so rotating any
                // earlier would sign the request with a key the backend cannot match and strand
                // the very data the user asked to remove.
                rotateIdentity()
                Result.success()
            }

            is DeviceDataDeletionResult.Failed ->
                if (result.retryable && runAttemptCount < MAX_ATTEMPTS) {
                    Result.retry()
                } else {
                    Result.failure()
                }
        }

    /**
     * Replaces both halves of the crowdsource identity so a later re-enable starts fresh instead
     * of re-attaching to the identity whose data was just deleted.
     */
    private fun rotateIdentity() {
        deviceIdStore.rotateDeviceId()
        syncSigningKeyStore.rotateSecret()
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
class DeviceDataDeletionScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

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
        WorkManager.getInstance(context).enqueueUniqueWork(
            DeviceDataDeletionWorker.WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }
}
