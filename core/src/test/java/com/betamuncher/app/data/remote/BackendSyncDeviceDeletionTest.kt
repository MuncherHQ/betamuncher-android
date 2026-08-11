package com.betamuncher.app.data.remote

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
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
import java.io.IOException
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.Base64

/**
 * Covers `DELETE /api/device` — the request the app sends when a user turns crowdsourcing off and
 * asks for the data they already shared to be erased.
 *
 * The signing scheme is the same one `/api/sync` uses, with the empty string as the signed body.
 * The expected signature below is pinned rather than recomputed with the production helper, so a
 * change to `signPayload` cannot quietly redefine what "correct" means.
 *
 * Robolectric only for a working `android.util.Log`; nothing here touches the framework otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackendSyncDeviceDeletionTest {

    private val okHttpClient = mockk<OkHttpClient>()
    private val deviceIdStore = mockk<DeviceIdStore>()
    private val syncSigningKeyStore = mockk<SyncSigningKeyStore>()

    private lateinit var service: BackendSyncService

    @Before
    fun setUp() {
        every { deviceIdStore.getDeviceId() } returns DEVICE_ID
        every { syncSigningKeyStore.getOrCreateSecret() } returns SIGNING_KEY
        service = BackendSyncService(okHttpClient, deviceIdStore, syncSigningKeyStore)
    }

    @Test
    fun `deleteDeviceData issues a signed DELETE to the device endpoint`() = runTest {
        val request = captureRequest(respondWith = response(204))

        assertEquals("DELETE", request.method)
        assertEquals("https://betamuncher.com/api/device", request.url.toString())
        assertEquals(DEVICE_ID, request.header("X-Device-Id"))
        assertTrue(request.header("X-Timestamp")!!.toLong() > 0)
        assertEquals(64, request.header("X-Signature")!!.length)
    }

    @Test
    fun `deleteDeviceData signs over the empty body with the request timestamp`() = runTest {
        val request = captureRequest(respondWith = response(204))

        val timestamp = request.header("X-Timestamp")!!
        val expected = hmacHex(
            key = Base64.getUrlDecoder().decode(SIGNING_KEY.trimEnd('=')),
            message = "$timestamp:$DEVICE_ID:",
        )
        assertEquals(expected, request.header("X-Signature"))

        // ...and the body really is empty, so the signature and the wire agree.
        assertEquals(0L, request.body!!.contentLength())
    }

    @Test
    fun `signing the empty body matches the pinned cross-repo vector`() {
        // Same key/device/timestamp as core/src/test/resources/sync-hmac-vector.json, but with the
        // empty body the delete endpoint expects. Pinned so the backend can be checked against it.
        assertEquals(
            EXPECTED_EMPTY_BODY_SIGNATURE,
            BackendSyncService.signPayload(
                secret = SIGNING_KEY,
                timestamp = VECTOR_TIMESTAMP,
                deviceId = DEVICE_ID,
                body = BackendSyncService.EMPTY_BODY,
            ),
        )
    }

    @Test
    fun `deleteDeviceData reports success on 204`() = runTest {
        stub(response(204))

        assertEquals(DeviceDataDeletionResult.Deleted, service.deleteDeviceData())
    }

    @Test
    fun `deleteDeviceData does not swallow failures`() = runTest {
        stub(response(500))

        val result = service.deleteDeviceData()

        assertTrue(result is DeviceDataDeletionResult.Failed)
        assertEquals(500, (result as DeviceDataDeletionResult.Failed).code)
    }

    @Test
    fun `server errors are retryable`() = runTest {
        listOf(500, 502, 503).forEach { code ->
            stub(response(code))

            val result = service.deleteDeviceData() as DeviceDataDeletionResult.Failed
            assertTrue("HTTP $code should be retryable", result.retryable)
        }
    }

    @Test
    fun `rejected requests are not retryable`() = runTest {
        // 401 (bad signature), 400 (malformed device id) and 413 (a body that should not exist)
        // fail identically on every replay.
        listOf(400, 401, 413).forEach { code ->
            stub(response(code))

            val result = service.deleteDeviceData() as DeviceDataDeletionResult.Failed
            assertFalse("HTTP $code should not be retryable", result.retryable)
        }
    }

    @Test
    fun `throttling is retryable even though it is a 4xx`() = runTest {
        // The backend throttles *failed authentications* per IP, not per device, so a user behind
        // carrier NAT can be handed a 429 for someone else's probing. It arrives with a
        // Retry-After: it means "later", not "never". Lumping it in with 400/401 abandoned a
        // deletion the user explicitly asked for. 408 is transient for the same reason.
        listOf(408, 429).forEach { code ->
            stub(response(code))

            val result = service.deleteDeviceData() as DeviceDataDeletionResult.Failed
            assertTrue("HTTP $code should be retryable", result.retryable)
            assertEquals(code, result.code)
        }
    }

    @Test
    fun `network failure is retryable and carries no status code`() = runTest {
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } throws IOException("offline")

        val result = service.deleteDeviceData() as DeviceDataDeletionResult.Failed

        assertTrue(result.retryable)
        assertNull(result.code)
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun captureRequest(respondWith: Response): Request {
        val slot = slot<Request>()
        val call = mockk<Call>()
        every { okHttpClient.newCall(capture(slot)) } returns call
        every { call.execute() } returns respondWith

        service.deleteDeviceData()

        return slot.captured
    }

    private fun stub(response: Response) {
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns call
        every { call.execute() } returns response
    }

    private fun response(code: Int): Response =
        Response.Builder()
            .request(Request.Builder().url("https://betamuncher.com/api/device").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "No Content" else "Error")
            .body("".toResponseBody("application/json".toMediaType()))
            .build()

    private fun hmacHex(key: ByteArray, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private companion object {
        // Read from the shared fixture rather than restated here: a second inline copy can
        // drift from the JSON, and a hardcoded key is indistinguishable from a live credential
        // to a secret scanner (gitleaks flagged exactly this).
        private val VECTOR = HmacVector.load()
        val SIGNING_KEY: String = VECTOR.signingKey
        val DEVICE_ID: String = VECTOR.deviceId
        val VECTOR_TIMESTAMP: String = VECTOR.timestamp
        const val EXPECTED_EMPTY_BODY_SIGNATURE =
            "b9093d8ee2b3e7aca7ca1b7b87b07735e1d58f4560c1b3ba11cfff08403b4e7a"
    }
}
