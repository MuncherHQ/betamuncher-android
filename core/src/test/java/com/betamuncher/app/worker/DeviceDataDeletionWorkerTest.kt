package com.betamuncher.app.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.remote.DeviceDataDeletionResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The worker is the thing that has to make the privacy promise stick: a transient failure must come
 * back later, and the device identity must only be retired once the server has actually confirmed
 * the deletion.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceDataDeletionWorkerTest {

    private val backendSyncService = mockk<BackendSyncService>()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `success completes the coordinated deletion`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns DeviceDataDeletionResult.Deleted

        val result = worker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        coVerify(exactly = 1) { backendSyncService.deleteDeviceData() }
    }

    @Test
    fun `transient failure retries without rotating`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns
            DeviceDataDeletionResult.Failed(retryable = true, code = 503)

        val result = worker(runAttemptCount = 0).doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        coVerify(exactly = 1) { backendSyncService.deleteDeviceData() }
    }

    @Test
    fun `network failure retries`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns
            DeviceDataDeletionResult.Failed(retryable = true, code = null)

        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
    }

    @Test
    fun `permanent failure gives up without rotating`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns
            DeviceDataDeletionResult.Failed(retryable = false, code = 401)

        val result = worker(runAttemptCount = 0).doWork()

        assertEquals(ListenableWorker.Result.failure(), result)
        coVerify(exactly = 1) { backendSyncService.deleteDeviceData() }
    }

    @Test
    fun `retries stop once the attempt budget is spent`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns
            DeviceDataDeletionResult.Failed(retryable = true, code = 503)

        val lastRetry = worker(runAttemptCount = DeviceDataDeletionWorker.MAX_ATTEMPTS - 1).doWork()
        val exhausted = worker(runAttemptCount = DeviceDataDeletionWorker.MAX_ATTEMPTS).doWork()

        assertEquals(ListenableWorker.Result.retry(), lastRetry)
        assertEquals(ListenableWorker.Result.failure(), exhausted)
    }

    private fun worker(runAttemptCount: Int = 0): DeviceDataDeletionWorker {
        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.runAttemptCount } returns runAttemptCount
        return DeviceDataDeletionWorker(
            context = context,
            params = params,
            backendSyncService = backendSyncService,
        )
    }
}
