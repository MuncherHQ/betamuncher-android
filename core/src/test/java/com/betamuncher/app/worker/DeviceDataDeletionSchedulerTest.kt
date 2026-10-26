package com.betamuncher.app.worker

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.cash.turbine.test
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.remote.TestPreferencesDataStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * What the scheduler asks of WorkManager, and how it reads the deletion's progress back. A mocked
 * [WorkManager] stands in for the real one: `work-testing` is deliberately not on the test
 * classpath (see core/build.gradle.kts).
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
        scheduler(MARKER_SET).resumeIfPending()

        verifyDeletionEnqueued()
    }

    @Test
    fun `resume leaves work manager alone when nothing is pending`() = runTest {
        scheduler(emptyPreferences()).resumeIfPending()
        scheduler(preferencesOf(PreferencesKeys.DEVICE_DATA_DELETION_PENDING to false)).resumeIfPending()

        // Not even looked up: an app start with nothing pending must not initialise WorkManager.
        assertEquals(0, workManagerLookups)
    }

    @Test
    fun `nothing requested reads as no deletion`() = runTest {
        givenWork()

        assertEquals(DeviceDataDeletionStatus.NONE, scheduler().observeStatus().first())
    }

    @Test
    fun `a deletion still waiting for a network reads as pending before the marker is set`() = runTest {
        // The worker sets the marker when it first runs, so a request made offline has no marker yet.
        givenWork(WorkInfo.State.ENQUEUED)

        assertEquals(DeviceDataDeletionStatus.PENDING, scheduler().observeStatus().first())
    }

    @Test
    fun `a deletion running or backing off reads as pending`() = runTest {
        givenWork(WorkInfo.State.RUNNING)
        assertEquals(DeviceDataDeletionStatus.PENDING, scheduler(MARKER_SET).observeStatus().first())

        // Between attempts WorkManager reports the work as ENQUEUED again.
        givenWork(WorkInfo.State.ENQUEUED)
        assertEquals(DeviceDataDeletionStatus.PENDING, scheduler(MARKER_SET).observeStatus().first())
    }

    @Test
    fun `a deletion the worker gave up on reads as failed`() = runTest {
        givenWork(WorkInfo.State.FAILED)

        assertEquals(DeviceDataDeletionStatus.FAILED, scheduler(MARKER_SET).observeStatus().first())
    }

    @Test
    fun `a pending marker with no work left to clear it reads as failed`() = runTest {
        // Finished work is pruned after a while; the marker is what still blocks uploads.
        givenWork()

        assertEquals(DeviceDataDeletionStatus.FAILED, scheduler(MARKER_SET).observeStatus().first())
    }

    @Test
    fun `a failed request reads as failed even if it never set the marker`() = runTest {
        // The deletion the user asked for did not happen, whether or not uploads were blocked.
        givenWork(WorkInfo.State.FAILED)

        assertEquals(DeviceDataDeletionStatus.FAILED, scheduler().observeStatus().first())
    }

    @Test
    fun `a completed deletion reads as no deletion`() = runTest {
        givenWork(WorkInfo.State.SUCCEEDED)

        assertEquals(DeviceDataDeletionStatus.NONE, scheduler().observeStatus().first())
    }

    @Test
    fun `status follows a retried deletion through to completion`() = runTest {
        val settings = TestPreferencesDataStore(MARKER_SET)
        val work = MutableStateFlow(listOf(workInfo(WorkInfo.State.FAILED)))
        every { workManager.getWorkInfosForUniqueWorkFlow(DeviceDataDeletionWorker.WORK_NAME) } returns work

        scheduler(settings).observeStatus().test {
            assertEquals(DeviceDataDeletionStatus.FAILED, awaitItem())

            work.value = listOf(workInfo(WorkInfo.State.ENQUEUED))
            assertEquals(DeviceDataDeletionStatus.PENDING, awaitItem())

            // The worker clears the marker before it reports success.
            settings.data.value = emptyPreferences()
            work.value = listOf(workInfo(WorkInfo.State.SUCCEEDED))
            assertEquals(DeviceDataDeletionStatus.NONE, awaitItem())

            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun givenWork(vararg states: WorkInfo.State) {
        every { workManager.getWorkInfosForUniqueWorkFlow(DeviceDataDeletionWorker.WORK_NAME) } returns
            flowOf(states.map(::workInfo))
    }

    private fun workInfo(state: WorkInfo.State) = WorkInfo(UUID.randomUUID(), state, emptySet())

    private fun verifyDeletionEnqueued() {
        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                DeviceDataDeletionWorker.WORK_NAME,
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>(),
            )
        }
    }

    private fun scheduler(preferences: Preferences = emptyPreferences()) = scheduler(TestPreferencesDataStore(preferences))

    private fun scheduler(settings: TestPreferencesDataStore) = DeviceDataDeletionScheduler(settings) {
        workManagerLookups++
        workManager
    }

    private companion object {
        val MARKER_SET = preferencesOf(PreferencesKeys.DEVICE_DATA_DELETION_PENDING to true)
    }
}
