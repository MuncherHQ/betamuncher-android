package com.betamuncher.app.data.remote

import android.util.Log
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Named

class BackendSyncService @Inject constructor(
    @param:Named("backend") private val okHttpClient: OkHttpClient,
    private val deviceIdStore: DeviceIdStore,
    private val syncSigningKeyStore: SyncSigningKeyStore,
) {

    /**
     * Send beta results to the backend. Fire-and-forget — failures are logged but not propagated.
     */
    suspend fun sync(reports: List<BetaStatusEntity>) = withContext(Dispatchers.IO) {
        if (reports.isEmpty()) return@withContext

        reports.chunked(MAX_APPS_PER_REQUEST).forEach { chunk ->
            postChunk(chunk)
        }
    }

    private fun postChunk(reports: List<BetaStatusEntity>) {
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

            if (shouldRegisterSigningKey) {
                retryWithSigningKey(request, secret)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Backend sync failed", e)
        }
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

    private fun buildSyncRequest(
        deviceId: String,
        timestamp: String,
        signature: String,
        json: String,
    ): Request =
        Request.Builder()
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

        /**
         * HMAC-SHA256 over "timestamp:deviceId:body", hex-encoded. Pure and deterministic so
         * the signing scheme can be verified in isolation.
         */
        fun signPayload(secret: String, timestamp: String, deviceId: String, body: String): String {
            val message = "$timestamp:$deviceId:$body"
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            return mac.doFinal(message.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
