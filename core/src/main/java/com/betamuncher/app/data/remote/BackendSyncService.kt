package com.betamuncher.app.data.remote

import android.util.Log
import com.betamuncher.core.BuildConfig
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
    @Named("backend") private val okHttpClient: OkHttpClient,
    private val deviceIdStore: DeviceIdStore,
) {

    /**
     * Send beta results to the backend. Fire-and-forget — failures are logged but not propagated.
     */
    suspend fun sync(reports: List<BetaStatusEntity>) = withContext(Dispatchers.IO) {
        if (reports.isEmpty()) return@withContext
        if (BuildConfig.SYNC_HMAC_SECRET.isBlank()) return@withContext

        reports.chunked(MAX_APPS_PER_REQUEST).forEach { chunk ->
            postChunk(chunk)
        }
    }

    private fun postChunk(reports: List<BetaStatusEntity>) {
        try {
            val deviceId = deviceIdStore.getDeviceId()
            val json = buildJsonBody(reports)
            val timestamp = System.currentTimeMillis().toString()
            val signature = signPayload(BuildConfig.SYNC_HMAC_SECRET, timestamp, deviceId, json)

            val request = Request.Builder()
                .url("$BASE_URL/api/sync")
                .header("X-Device-Id", deviceId)
                .header("X-Timestamp", timestamp)
                .header("X-Signature", signature)
                .header("Content-Type", "application/json")
                .post(json.toRequestBody("application/json".toMediaType()))
                .build()

            val response = okHttpClient.newCall(request).execute()
            response.use {
                if (!it.isSuccessful) {
                    // Log the status only — response bodies can contain data and are readable via logcat.
                    Log.w(TAG, "Backend sync returned HTTP ${it.code}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Backend sync failed", e)
        }
    }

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
