package com.betamuncher.app.data.remote

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackendSyncPrivacyTest {
    private val client = mockk<OkHttpClient>()
    private val deviceIdStore = mockk<DeviceIdStore>(relaxed = true)
    private val signingKeyStore = mockk<SyncSigningKeyStore>(relaxed = true)
    private val settings = TestPreferencesDataStore(consent(enabled = true))
    private val preferences = settings.data
    private lateinit var service: BackendSyncService

    @Before
    fun setUp() {
        every { deviceIdStore.getDeviceId() } returns HmacVector.load().deviceId
        every { signingKeyStore.getOrCreateSecret() } returns HmacVector.load().signingKey
        every { deviceIdStore.rotateDeviceId() } returns true
        every { signingKeyStore.rotateSecret() } returns true
        service = BackendSyncService(client, deviceIdStore, signingKeyStore, settings, NoSyncAttestation())
    }

    @Test
    fun `upload requires completed consent and current opt in`() = runTest {
        preferences.value = consent(enabled = false)
        service.sync(reports(1))
        preferences.value = preferencesOf(PreferencesKeys.CROWDSOURCE_ENABLED to true)
        service.sync(reports(1))
        verify(exactly = 0) { client.newCall(any()) }
    }

    @Test
    fun `opting out during a chunk stops subsequent chunks`() = runTest {
        respond { request ->
            preferences.value = consent(enabled = false)
            response(request, 200)
        }

        service.sync(reports(501))

        verify(exactly = 1) { client.newCall(any()) }
    }

    @Test
    fun `opting out suppresses signing key registration retry`() = runTest {
        respond { request ->
            preferences.value = consent(enabled = false)
            response(request, 401)
        }

        service.sync(reports(1))

        verify(exactly = 1) { client.newCall(any()) }
    }

    @Test
    fun `deletion waits for admitted upload and rotates before later uploads`() = runTest {
        val uploadStarted = CompletableDeferred<Unit>()
        val finishUpload = CountDownLatch(1)
        val deletionStarted = CountDownLatch(1)
        val events = Collections.synchronizedList(mutableListOf<String>())
        respond { request ->
            events.add(request.method)
            if (request.method == "POST") {
                uploadStarted.complete(Unit)
                check(finishUpload.await(5, TimeUnit.SECONDS))
            } else {
                deletionStarted.countDown()
            }
            response(request, if (request.method == "DELETE") 204 else 200)
        }
        every { deviceIdStore.rotateDeviceId() } answers {
            events.add("rotate-id")
            true
        }
        every { signingKeyStore.rotateSecret() } answers {
            events.add("rotate-key")
            true
        }

        val upload = async(Dispatchers.IO) { service.sync(reports(501)) }
        uploadStarted.await()
        preferences.value = consent(enabled = false)
        val deletion = async(Dispatchers.IO) { service.deleteDeviceData() }
        try {
            assertFalse("DELETE must wait for the outstanding POST", deletionStarted.await(200, TimeUnit.MILLISECONDS))
        } finally {
            finishUpload.countDown()
        }
        upload.await()
        assertEquals(DeviceDataDeletionResult.Deleted, deletion.await())
        assertEquals(listOf("POST", "DELETE", "rotate-id", "rotate-key"), events)

        // A stale caller entering after deletion must also obey the latest consent.
        service.sync(reports(1))
        assertEquals(4, events.size)

        preferences.value = consent(enabled = true)
        every { deviceIdStore.getDeviceId() } returns "new-device"
        respond { request ->
            assertEquals("new-device", request.header("X-Device-Id"))
            response(request, 200)
        }
        service.sync(reports(1))
        verify(exactly = 3) { client.newCall(any()) }
    }

    @Test
    fun `failed identity persistence blocks uploads until deletion retry completes`() = runTest {
        respond { request -> response(request, 204) }
        every { deviceIdStore.rotateDeviceId() } returns false

        assertEquals(DeviceDataDeletionResult.Failed(retryable = true, code = null), service.deleteDeviceData())
        assertTrue(preferences.value[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] == true)
        verify(exactly = 0) { signingKeyStore.rotateSecret() }

        // A recreated service has no in-memory knowledge of the deletion. The stored marker must
        // still exclude uploads even when the user explicitly re-enables crowdsourcing.
        settings.edit { it[PreferencesKeys.CROWDSOURCE_ENABLED] = true }
        val restarted = BackendSyncService(client, deviceIdStore, signingKeyStore, settings, NoSyncAttestation())
        restarted.sync(reports(1))
        verify(exactly = 1) { client.newCall(any()) }

        every { deviceIdStore.rotateDeviceId() } returns true
        assertEquals(DeviceDataDeletionResult.Deleted, restarted.deleteDeviceData())
        assertNull(preferences.value[PreferencesKeys.DEVICE_DATA_DELETION_PENDING])
    }

    @Test
    fun `partial identity rotation remains blocked across restart until both writes succeed`() = runTest {
        var deviceId = HmacVector.load().deviceId
        every { deviceIdStore.getDeviceId() } answers { deviceId }
        every { deviceIdStore.rotateDeviceId() } answers {
            deviceId = "new-device"
            true
        }
        every { signingKeyStore.rotateSecret() } returns false
        val requests = mutableListOf<Request>()
        respond { request ->
            if (request.method == "DELETE") {
                assertTrue(preferences.value[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] == true)
            }
            requests += request
            response(request, if (request.method == "DELETE") 204 else 200)
        }

        assertEquals(DeviceDataDeletionResult.Failed(retryable = true, code = null), service.deleteDeviceData())
        assertTrue(preferences.value[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] == true)
        assertEquals("new-device", deviceId)
        val restarted = BackendSyncService(client, deviceIdStore, signingKeyStore, settings, NoSyncAttestation())
        restarted.sync(reports(1))
        assertEquals(listOf("DELETE"), requests.map { it.method })

        every { signingKeyStore.rotateSecret() } returns true
        assertEquals(DeviceDataDeletionResult.Deleted, restarted.deleteDeviceData())
        assertNull(preferences.value[PreferencesKeys.DEVICE_DATA_DELETION_PENDING])
        restarted.sync(reports(1))

        assertEquals(listOf("DELETE", "DELETE", "POST"), requests.map { it.method })
        assertEquals("new-device", requests.last().header("X-Device-Id"))
    }

    private fun respond(block: (Request) -> Response) {
        every { client.newCall(any()) } answers {
            val request = firstArg<Request>()
            mockk<Call> { every { execute() } answers { block(request) } }
        }
    }

    private fun response(request: Request, code: Int) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("test")
        .body("".toResponseBody())
        .build()

    private fun reports(count: Int) = List(count) { index ->
        BetaStatusEntity("com.example.app$index", "App $index", "OPEN", 1)
    }

    private fun consent(enabled: Boolean) = preferencesOf(
        PreferencesKeys.PRIVACY_CONSENT_COMPLETED to true,
        PreferencesKeys.CROWDSOURCE_ENABLED to enabled,
    )
}
