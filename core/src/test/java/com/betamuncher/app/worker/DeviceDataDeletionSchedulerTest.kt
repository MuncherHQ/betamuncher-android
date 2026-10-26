package com.betamuncher.app.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import io.mockk.mockk
import io.mockk.verify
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

    @Test
    fun `requesting a deletion keeps one that is already queued`() {
        // KEEP, not REPLACE: asking again must not restart a queued deletion's backoff clock.
        scheduler().requestDeletion()

        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                DeviceDataDeletionWorker.WORK_NAME,
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>(),
            )
        }
    }

    private fun scheduler() = DeviceDataDeletionScheduler { workManager }
}
