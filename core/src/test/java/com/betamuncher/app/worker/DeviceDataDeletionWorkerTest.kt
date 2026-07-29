package com.betamuncher.app.worker

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.remote.DeviceDataDeletionResult
import com.betamuncher.app.data.remote.DeviceIdStore
import com.betamuncher.app.data.remote.SyncSigningKeyStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
    private val deviceIdStore = mockk<DeviceIdStore>(relaxed = true)
    private val syncSigningKeyStore = mockk<SyncSigningKeyStore>(relaxed = true)

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `success rotates the device identity`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns DeviceDataDeletionResult.Deleted

        val result = worker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 1) { deviceIdStore.rotateDeviceId() }
        verify(exactly = 1) { syncSigningKeyStore.rotateSecret() }
    }

    @Test
    fun `transient failure retries without rotating`() = runTest {
        coEvery { backendSyncService.deleteDeviceData() } returns
            DeviceDataDeletionResult.Failed(retryable = true, code = 503)

        val result = worker(runAttemptCount = 0).doWork()

        assertEquals(ListenableWorker.Result.retry(), result)
        // Rotating on a failed delete would strand the data: the retry would be signed with a key
        // the backend cannot match to the rows the user asked to remove.
        verify(exactly = 0) { deviceIdStore.rotateDeviceId() }
        verify(exactly = 0) { syncSigningKeyStore.rotateSecret() }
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
        verify(exactly = 0) { deviceIdStore.rotateDeviceId() }
        verify(exactly = 0) { syncSigningKeyStore.rotateSecret() }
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
            deviceIdStore = deviceIdStore,
            syncSigningKeyStore = syncSigningKeyStore,
        )
    }
}
