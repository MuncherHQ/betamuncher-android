package com.betamuncher.app.worker

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.remote.DeviceDataDeletionResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
         * Retries before the worker gives up. With a 30 s exponential backoff, ten retries add up to
         * about 8.5 hours of waiting (30 s × (2^10 − 1)) — not days. Time offline costs nothing:
         * the work only runs while the network constraint is met, so a phone that stays offline
         * spends no attempts. What the budget covers is the server failing while the device is
         * online — a backend outage, or an IP throttled by the backend's 429s.
         *
         * Running out is not the end of the request: the pending marker stays set, and
         * [DeviceDataDeletionScheduler.resumeIfPending] queues it again on the next app start.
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
    private val settingsDataStore: DataStore<Preferences>,
    // Resolved on each use rather than at injection: WorkManager initialises on demand from the
    // Application's configuration, which is not ready while the Application is still being injected.
    private val workManager: () -> WorkManager,
) {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        settingsDataStore: DataStore<Preferences>,
    ) : this(settingsDataStore, { WorkManager.getInstance(context) })

    /**
     * Re-queues a deletion that was started but never confirmed. Called on every app start.
     *
     * [BackendSyncService.deleteDeviceData] sets the pending marker before it contacts the server,
     * clears it only once the erase is confirmed and the identity retired, and uploads are refused
     * while it is set. When the worker gives up — attempts spent, or a rejection it cannot retry —
     * nothing else would ever run it again: sharing would stay blocked for good, even after the user
     * turned it back on, and the deletion they asked for would never finish.
     *
     * Safe to call unconditionally: KEEP leaves a deletion that is still queued alone, and a
     * finished one is replaced by a fresh attempt.
     */
    suspend fun resumeIfPending() {
        if (settingsDataStore.data.first()[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] == true) {
            requestDeletion()
        }
    }

    /**
     * What has become of the deletion the user asked for, for Settings to show.
     *
     * Neither source is enough alone: the work exists before the worker has set the pending marker
     * (it waits for a network first), and the marker outlives the work once the worker gives up.
     */
    fun observeStatus(): Flow<DeviceDataDeletionStatus> = combine(
        settingsDataStore.data.map { it[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] == true },
        workManager().getWorkInfosForUniqueWorkFlow(DeviceDataDeletionWorker.WORK_NAME),
    ) { markerSet, work -> DeviceDataDeletionStatus.of(markerSet, work.map { it.state }) }
        .distinctUntilChanged()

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

/** Where a requested deletion of crowdsourced data stands, as Settings shows it. */
enum class DeviceDataDeletionStatus {
    /** Nothing outstanding: never requested, or the last request completed. */
    NONE,

    /** Queued, waiting for a network, backing off, or running. */
    PENDING,

    /**
     * Nothing is working on it any more: the worker gave up, or the pending marker is set with no
     * work left to clear it. Only a retry gets it moving again — or, while the marker is set, the
     * next app start.
     */
    FAILED,
    ;

    companion object {
        internal fun of(markerSet: Boolean, workStates: List<WorkInfo.State>): DeviceDataDeletionStatus = when {
            workStates.any { !it.isFinished } -> PENDING
            markerSet -> FAILED
            workStates.any { it == WorkInfo.State.FAILED || it == WorkInfo.State.CANCELLED } -> FAILED
            else -> NONE
        }
    }
}
