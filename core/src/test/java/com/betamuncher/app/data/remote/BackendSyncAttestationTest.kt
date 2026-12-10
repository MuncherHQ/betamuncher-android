package com.betamuncher.app.data.remote

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackendSyncAttestationTest {
    private val client = mockk<OkHttpClient>()
    private val deviceIdStore = mockk<DeviceIdStore>(relaxed = true)
    private val signingKeyStore = mockk<SyncSigningKeyStore>(relaxed = true)
    private val settings = TestPreferencesDataStore(
        preferencesOf(
            PreferencesKeys.PRIVACY_CONSENT_COMPLETED to true,
            PreferencesKeys.CROWDSOURCE_ENABLED to true,
        ),
    )
    private val attestation = RecordingAttestation()
    private val requests = mutableListOf<Request>()
    private var responseCodes = ArrayDeque<Int>()

    private val service = BackendSyncService(client, deviceIdStore, signingKeyStore, settings, attestation)

    @Before
    fun setUp() {
        every { deviceIdStore.getDeviceId() } returns HmacVector.load().deviceId
        every { signingKeyStore.getOrCreateSecret() } returns HmacVector.load().signingKey
        every { client.newCall(any()) } answers {
            val request = firstArg<Request>()
            requests += request
            mockk<Call> { every { execute() } answers { response(request, responseCodes.removeFirstOrNull() ?: 200) } }
        }
    }

    @Test
    fun `request hash is SHA-256 of the exact message the HMAC signs`() {
        // printf '1:device:{}' | sha256sum
        assertEquals(
            "bf75ee8c23e81fb5c32bc8a94e35a413e0da941f45f4ac74ebe2f48ea4d1caa9",
            SyncAttestation.requestHash("1", "device", "{}"),
        )
    }

    @Test
    fun `an upload carries a token bound to its own timestamp, device id and body`() = runTest {
        service.sync(reports(1))

        val request = requests.single()
        val expectedHash = SyncAttestation.requestHash(
            request.header("X-Timestamp")!!,
            request.header("X-Device-Id")!!,
            bodyOf(request),
        )
        assertEquals(listOf(expectedHash), attestation.hashes)
        assertEquals("token-for-$expectedHash", request.header("X-Play-Integrity"))
    }

    @Test
    fun `an accepted attested upload is remembered and not repeated within a day`() = runTest {
        service.sync(reports(1))
        assertNotNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])

        service.sync(reports(1))

        assertEquals(1, attestation.hashes.size)
        assertNull(requests.last().header("X-Play-Integrity"))
    }

    @Test
    fun `a day after the last attestation the next upload attests again`() = runTest {
        val dayAndAMinuteAgo = System.currentTimeMillis() - BackendSyncService.ATTESTATION_INTERVAL_MS - 60_000
        settings.edit { it[PreferencesKeys.SYNC_ATTESTED_AT] = dayAndAMinuteAgo }

        service.sync(reports(1))

        assertEquals(1, attestation.hashes.size)
        assertTrue(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT]!! > dayAndAMinuteAgo)
    }

    @Test
    fun `a new device id attests even within a day of the old one`() = runTest {
        settings.edit {
            it[PreferencesKeys.SYNC_ATTESTED_AT] = System.currentTimeMillis()
            it[PreferencesKeys.SYNC_ATTESTED_DEVICE_ID] = "a-device-id-recovery-replaced"
        }

        service.sync(reports(1))

        assertEquals(1, attestation.hashes.size)
        assertEquals(HmacVector.load().deviceId, settings.data.value[PreferencesKeys.SYNC_ATTESTED_DEVICE_ID])
    }

    @Test
    fun `a clock set back does not suppress attestation forever`() = runTest {
        settings.edit { it[PreferencesKeys.SYNC_ATTESTED_AT] = System.currentTimeMillis() + 10 * 86_400_000L }

        service.sync(reports(1))

        assertEquals(1, attestation.hashes.size)
    }

    @Test
    fun `a rejected upload is not remembered as attested`() = runTest {
        responseCodes = ArrayDeque(listOf(500))

        service.sync(reports(1))

        assertNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])
    }

    @Test
    fun `the key registration retry carries the same token and counts as accepted`() = runTest {
        responseCodes = ArrayDeque(listOf(401, 200))

        service.sync(reports(1))

        assertEquals(2, requests.size)
        assertEquals(requests[0].header("X-Play-Integrity"), requests[1].header("X-Play-Integrity"))
        assertNotNull(requests[1].header("X-Device-Signing-Key"))
        assertNotNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])
    }

    @Test
    fun `a build that cannot attest uploads exactly as before`() = runTest {
        attestation.answer = null

        service.sync(reports(1))

        assertNull(requests.single().header("X-Play-Integrity"))
        assertNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])
    }

    @Test
    fun `an oversized or blank token is not sent`() = runTest {
        attestation.answer = { "x".repeat(BackendSyncService.MAX_INTEGRITY_TOKEN_CHARS + 1) }
        service.sync(reports(1))
        attestation.answer = { " " }
        service.sync(reports(1))

        assertTrue(requests.none { it.header("X-Play-Integrity") != null })
    }

    @Test
    fun `only the first chunk of a large upload attests`() = runTest {
        service.sync(reports(501))

        assertEquals(2, requests.size)
        assertNotNull(requests[0].header("X-Play-Integrity"))
        assertNull(requests[1].header("X-Play-Integrity"))
    }

    @Test
    fun `retiring the identity forgets the attestation`() = runTest {
        every { deviceIdStore.rotateDeviceId() } returns true
        every { signingKeyStore.rotateSecret() } returns true
        settings.edit {
            it[PreferencesKeys.SYNC_ATTESTED_AT] = System.currentTimeMillis()
            it[PreferencesKeys.SYNC_ATTESTED_DEVICE_ID] = HmacVector.load().deviceId
        }

        assertEquals(DeviceDataDeletionResult.Deleted, service.deleteDeviceData())

        assertNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])
        assertNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_DEVICE_ID])
    }

    @Test
    fun `turning sharing off while a token is fetched sends nothing`() = runTest {
        attestation.beforeAnswer = { settings.edit { it[PreferencesKeys.CROWDSOURCE_ENABLED] = false } }

        service.sync(reports(501))

        assertTrue(requests.isEmpty())
        assertNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])
    }

    @Test
    fun `turning sharing off while attestation prepares sends no digest to Play`() = runTest {
        attestation.onPrepare = { settings.edit { it[PreferencesKeys.CROWDSOURCE_ENABLED] = false } }

        service.sync(reports(1))

        assertTrue(attestation.hashes.isEmpty())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `a build that cannot prepare never asks for a token`() = runTest {
        attestation.prepared = false

        service.sync(reports(1))

        assertTrue(attestation.hashes.isEmpty())
        assertNull(requests.single().header("X-Play-Integrity"))
    }

    @Test
    fun `a token that never arrives does not hold up the upload`() = runTest {
        service.attestationTimeoutMs = 50
        attestation.beforeAnswer = { awaitCancellation() }

        service.sync(reports(1))

        assertNull(requests.single().header("X-Play-Integrity"))
        assertNull(settings.data.value[PreferencesKeys.SYNC_ATTESTED_AT])
    }

    private class RecordingAttestation : SyncAttestation {
        val hashes = mutableListOf<String>()
        var answer: ((String) -> String)? = { hash -> "token-for-$hash" }
        var beforeAnswer: suspend () -> Unit = {}
        var onPrepare: suspend () -> Unit = {}
        var prepared = true

        override suspend fun prepare(): Boolean {
            onPrepare()
            return prepared
        }

        override suspend fun token(requestHash: String): String? {
            hashes += requestHash
            beforeAnswer()
            return answer?.invoke(requestHash)
        }
    }

    private fun bodyOf(request: Request): String = Buffer().also { request.body!!.writeTo(it) }.readUtf8()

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
}
