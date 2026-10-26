package com.betamuncher.app.worker

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.remote.TestPreferencesDataStore
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the scheduler asks of WorkManager. A mocked [WorkManager] stands in for the real one:
 * `work-testing` is deliberately not on the test classpath (see core/build.gradle.kts).
 *
 * Robolectric because building a work request touches framework classes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceDataDeletionSchedulerTest {

    private val workManager = mockk<WorkManager>(relaxed = true)
    private var workManagerLookups = 0

    @Test
    fun `requesting a deletion keeps one that is already queued`() {
        // KEEP, not REPLACE: asking again must not restart a queued deletion's backoff clock.
        scheduler().requestDeletion()

        verifyDeletionEnqueued()
    }

    @Test
    fun `resume re-queues a deletion the pending marker says never finished`() = runTest {
        // The worker gave up (attempts spent, or a non-retryable rejection) and left the marker set.
        // Uploads stay blocked until a deletion clears it, so something has to run one again.
        scheduler(preferencesOf(PreferencesKeys.DEVICE_DATA_DELETION_PENDING to true)).resumeIfPending()

        verifyDeletionEnqueued()
    }

    @Test
    fun `resume leaves work manager alone when nothing is pending`() = runTest {
        scheduler(emptyPreferences()).resumeIfPending()
        scheduler(preferencesOf(PreferencesKeys.DEVICE_DATA_DELETION_PENDING to false)).resumeIfPending()

        // Not even looked up: an app start with nothing pending must not initialise WorkManager.
        assertEquals(0, workManagerLookups)
    }

    private fun verifyDeletionEnqueued() {
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                DeviceDataDeletionWorker.WORK_NAME,
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>(),
            )
        }
    }

    private fun scheduler(preferences: Preferences = emptyPreferences()): DeviceDataDeletionScheduler {
        val settings = TestPreferencesDataStore(preferences)
        return DeviceDataDeletionScheduler(settings) {
            workManagerLookups++
            workManager
        }
    }
}
