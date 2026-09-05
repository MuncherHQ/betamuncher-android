package com.betamuncher.app.data.remote

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.util.DemoMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class BackendSyncService @Inject constructor(
    @param:Named("backend") private val okHttpClient: OkHttpClient,
    private val deviceIdStore: DeviceIdStore,
    private val syncSigningKeyStore: SyncSigningKeyStore,
    private val settingsDataStore: DataStore<Preferences>,
) {

    // All uploads and deletion/rotation share this lock. Deletion must wait for an admitted
    // request to finish, otherwise its registration retry could resurrect the retired identity.
    private val identityMutex = Mutex()

    /**
     * Send beta results to the backend. Fire-and-forget — failures are logged but not propagated.
     */
    suspend fun sync(reports: List<BetaStatusEntity>) = withContext(Dispatchers.IO) {
        if (reports.isEmpty()) return@withContext

        reports.chunked(MAX_APPS_PER_REQUEST).forEach { chunk ->
            identityMutex.withLock {
                if (!canUpload()) return@withContext
                postChunk(chunk)
            }
        }
    }

    private suspend fun canUpload(): Boolean {
        val prefs = settingsDataStore.data.first()
        return prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] == true &&
            prefs[PreferencesKeys.CROWDSOURCE_ENABLED] == true &&
            prefs[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] != true &&
            !(DemoMode.IS_SUPPORTED && DemoMode.isActive)
    }

    private suspend fun postChunk(reports: List<BetaStatusEntity>) {
        try {
            val deviceId = deviceIdStore.getDeviceId()
            val secret = syncSigningKeyStore.getOrCreateSecret()
            val json = buildJsonBody(reports)
            val timestamp = System.currentTimeMillis().toString()
            val signature = signPayload(secret, timestamp, deviceId, json)

            val request = buildSyncRequest(
                deviceId = deviceId,
                timestamp = timestamp,
                signature = signature,
                json = json,
            )

            val shouldRegisterSigningKey = okHttpClient.newCall(request).execute().use {
                if (it.code == HTTP_UNAUTHORIZED) {
                    true
                } else {
                    if (!it.isSuccessful) {
                        // Log the status only — response bodies can contain data and are readable via logcat.
                        Log.w(TAG, "Backend sync returned HTTP ${it.code}")
                    }
                    false
                }
            }

            if (shouldRegisterSigningKey && canUpload()) {
                retryWithSigningKey(request, secret)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Backend sync failed", e)
        }
    }

    /**
     * Ask the backend to erase everything this device has ever crowdsourced.
     *
     * Unlike [sync], failures are **returned, not swallowed**: this backs a privacy promise, so
     * the caller ([com.betamuncher.app.worker.DeviceDataDeletionWorker]) has to be able to tell a
     * "come back later" failure from a permanent one and retry accordingly.
     *
     * The request is signed exactly like a sync request except that the signed body is the empty
     * string — see [signPayload]. A 204 is the success case and is idempotent server-side, so a
     * device the backend never heard of also reports success.
     */
    suspend fun deleteDeviceData(): DeviceDataDeletionResult = withContext(Dispatchers.IO) {
        identityMutex.withLock {
            try {
                // Persist before touching the server. The marker also excludes uploads after
                // process death, partial rotation, or re-enabling crowdsourcing during retries.
                settingsDataStore.edit { it[PreferencesKeys.DEVICE_DATA_DELETION_PENDING] = true }
                val result = performDeletion()
                if (result != DeviceDataDeletionResult.Deleted) return@withLock result

                // Keep both writes inside the upload exclusion window. No new request may read
                // the old identity, or a new id paired with the old key, after a successful erase.
                if (!deviceIdStore.rotateDeviceId() || !syncSigningKeyStore.rotateSecret()) {
                    return@withLock DeviceDataDeletionResult.Failed(retryable = true, code = null)
                }
                settingsDataStore.edit { it.remove(PreferencesKeys.DEVICE_DATA_DELETION_PENDING) }
                DeviceDataDeletionResult.Deleted
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Device data deletion could not persist identity retirement", e)
                DeviceDataDeletionResult.Failed(retryable = true, code = null)
            }
        }
    }

    private fun performDeletion(): DeviceDataDeletionResult = try {
        val deviceId = deviceIdStore.getDeviceId()
        val secret = syncSigningKeyStore.getOrCreateSecret()
        val timestamp = System.currentTimeMillis().toString()
        val signature = signPayload(secret, timestamp, deviceId, EMPTY_BODY)

        val request = Request.Builder()
            .url("$BASE_URL/api/device")
            .header("X-Device-Id", deviceId)
            .header("X-Timestamp", timestamp)
            .header("X-Signature", signature)
            .delete()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            when {
                response.isSuccessful -> DeviceDataDeletionResult.Deleted

                // "Come back later", not "no": the backend sends 429 with a Retry-After when
                // the caller's IP has tripped the failed-auth throttle. That counter is keyed
                // on IP rather than device, so a user behind carrier NAT can be throttled by
                // someone else's probing -- treating it as permanent would abandon a deletion
                // the user asked for, which is the exact failure this worker exists to avoid.
                response.code in RETRY_LATER_CODES ->
                    DeviceDataDeletionResult.Failed(retryable = true, code = response.code)

                // Any other 4xx means the backend rejected *this* request (bad signature,
                // malformed id). Replaying it verbatim would be rejected the same way, so
                // don't spin on it.
                response.code in HTTP_CLIENT_ERRORS ->
                    DeviceDataDeletionResult.Failed(retryable = false, code = response.code)

                else -> DeviceDataDeletionResult.Failed(retryable = true, code = response.code)
            }.also {
                if (it is DeviceDataDeletionResult.Failed) {
                    // Status only — response bodies are readable via logcat.
                    Log.w(TAG, "Device data deletion returned HTTP ${response.code}")
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Offline, DNS failure, pinning failure mid-rotation — all worth another attempt.
        Log.w(TAG, "Device data deletion failed", e)
        DeviceDataDeletionResult.Failed(retryable = true, code = null)
    }

    private fun retryWithSigningKey(request: Request, secret: String) {
        val retryRequest = request.newBuilder()
            .header("X-Device-Signing-Key", secret)
            .build()

        okHttpClient.newCall(retryRequest).execute().use {
            if (!it.isSuccessful) {
                // Log the status only — response bodies can contain data and are readable via logcat.
                Log.w(TAG, "Backend sync returned HTTP ${it.code}")
            }
        }
    }

    private fun buildSyncRequest(deviceId: String, timestamp: String, signature: String, json: String): Request = Request.Builder()
        .url("$BASE_URL/api/sync")
        .header("X-Device-Id", deviceId)
        .header("X-Timestamp", timestamp)
        .header("X-Signature", signature)
        .header("Content-Type", JSON_CONTENT_TYPE)
        .post(json.toRequestBody(JSON_CONTENT_TYPE.toMediaType()))
        .build()

    private fun buildJsonBody(reports: List<BetaStatusEntity>): String {
        val appsArray = JSONArray()
        for (report in reports) {
            val obj = JSONObject()
            obj.put("packageName", report.packageName)
            obj.put("appName", report.appName)
            obj.put("status", report.status)
            appsArray.put(obj)
        }
        val root = JSONObject()
        root.put("apps", appsArray)
        return root.toString()
    }

    companion object {
        private const val TAG = "BackendSyncService"
        private const val BASE_URL = "https://betamuncher.com"
        private const val MAX_APPS_PER_REQUEST = 500
        private const val HTTP_UNAUTHORIZED = 401
        private const val JSON_CONTENT_TYPE = "application/json"

        /** 4xx: the backend rejected this specific request. */
        private val HTTP_CLIENT_ERRORS = 400..499

        /**
         * The 4xx codes that are transient despite being 4xx — 408 Request Timeout and 429 Too
         * Many Requests. Both mean the same request can succeed later, so they belong with the
         * 5xx-style retries rather than with the permanent rejections.
         */
        private val RETRY_LATER_CODES = setOf(408, 429)

        /** DELETE /api/device carries no body, and the signature covers that empty body. */
        internal const val EMPTY_BODY = ""

        /**
         * HMAC-SHA256 over "timestamp:deviceId:body", hex-encoded. Pure and deterministic so
         * the signing scheme can be verified in isolation.
         *
         * [secret] is the Base64-URL text produced by [SyncSigningKeyStore]; the MAC is keyed
         * with the *decoded* raw bytes, which is what the backend (`src/lib/hmac.ts` →
         * `decodeDeviceSigningKey`) uses. Keying with the Base64 text itself would never verify.
         * The shared golden vector in `core/src/test/resources/sync-hmac-vector.json` pins this
         * contract on both sides.
         */
        fun signPayload(secret: String, timestamp: String, deviceId: String, body: String): String {
            val message = "$timestamp:$deviceId:$body"
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(decodeSecret(secret), "HmacSHA256"))
            return mac.doFinal(message.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }

        /**
         * Decode a Base64 signing secret to its raw key bytes. Accepts both URL-safe (`-_`) and
         * standard (`+/`) alphabets and tolerates missing padding, mirroring the backend's
         * `decodeDeviceSigningKey` normalization. Uses [java.util.Base64] rather than
         * `android.util.Base64` so [signPayload] stays a pure JVM function (minSdk 26 ships it).
         */
        private fun decodeSecret(secret: String): ByteArray {
            val normalized = secret.trim()
                .replace('+', '-')
                .replace('/', '_')
                .trimEnd('=')
            return Base64.getUrlDecoder().decode(normalized)
        }
    }
}

/**
 * Outcome of a crowdsource-data deletion request.
 *
 * [Failed.retryable] is the only thing the caller needs to decide between backing off and giving
 * up; [Failed.code] is null for network or local persistence failures.
 */
sealed interface DeviceDataDeletionResult {

    /** The backend erased the rows and both replacement identity values were persisted. */
    data object Deleted : DeviceDataDeletionResult

    data class Failed(val retryable: Boolean, val code: Int?) : DeviceDataDeletionResult
}
