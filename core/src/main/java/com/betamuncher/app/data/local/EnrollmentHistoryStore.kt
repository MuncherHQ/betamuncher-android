package com.betamuncher.app.data.local

import android.content.Context
import com.betamuncher.app.data.model.EnrollmentRecord
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rolling log of the most recent [MAX_RECORDS] in-app enroll and leave actions, manual and automatic.
 *
 * Deliberately *not* a Room table: this is a capped, append-only display log with no queries, no
 * relations, and no migration story worth a schema version. Preferences DataStore is the settings
 * store per ADR-0009 and holds scalars, not lists, so a small JSON blob in its own
 * SharedPreferences file is the least machinery that fits.
 */
@Singleton
class EnrollmentHistoryStore @Inject constructor(@ApplicationContext private val context: Context) {
    // SharedPreferences reads its backing file on first access, on the calling thread. Hilt
    // constructs singletons on whichever thread injects first — often main — so both the handle
    // and the initial parse are deferred until something actually collects or records.
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val _history = MutableStateFlow<List<EnrollmentRecord>>(emptyList())

    @Volatile
    private var loaded = false

    val history: Flow<List<EnrollmentRecord>> = _history.onStart { ensureLoaded() }

    /**
     * Appends a verified action. [source] defaults to [EnrollmentSource.AUTOMATIC] because
     * auto-enroll was the only writer before manual actions were recorded; records persisted
     * without a source load the same way, which is accurate for every one of them.
     */
    suspend fun record(
        packageName: String,
        appName: String,
        status: EnrollmentStatus,
        source: EnrollmentSource = EnrollmentSource.AUTOMATIC,
    ) {
        withContext(Dispatchers.IO) {
            ensureLoaded()
            val record = EnrollmentRecord(
                packageName = packageName,
                appName = appName,
                enrolledAt = Instant.now(),
                status = status,
                source = source,
            )
            val updated = (listOf(record) + _history.value)
                .distinctBy { "${it.packageName}:${it.enrolledAt.toEpochMilli()}:${it.status}" }
                .take(MAX_RECORDS)
            _history.value = updated
            persist(updated)
        }
    }

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        _history.value = readAll()
    }

    private fun readAll(): List<EnrollmentRecord> {
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (_: JSONException) {
            // A corrupt or partially written blob costs the user a display-only log, so it is
            // dropped rather than propagated. Nothing downstream depends on this data.
            return emptyList()
        }
        // An unreadable record — a status this build no longer has, a missing field — is skipped
        // on its own rather than taking the rest of the log down with it.
        return (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.toRecordOrNull() }
    }

    private fun JSONObject.toRecordOrNull(): EnrollmentRecord? {
        val status = EnrollmentStatus.entries.firstOrNull { it.name == optString("status") } ?: return null
        return try {
            EnrollmentRecord(
                packageName = getString("packageName"),
                appName = getString("appName"),
                enrolledAt = Instant.ofEpochMilli(getLong("enrolledAt")),
                status = status,
                source = EnrollmentSource.entries.firstOrNull { it.name == optString("source") } ?: EnrollmentSource.AUTOMATIC,
            )
        } catch (_: JSONException) {
            null
        }
    }

    private fun persist(records: List<EnrollmentRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(
                JSONObject()
                    .put("packageName", record.packageName)
                    .put("appName", record.appName)
                    .put("enrolledAt", record.enrolledAt.toEpochMilli())
                    .put("status", record.status.name)
                    .put("source", record.source.name),
            )
        }
        prefs.edit().putString(KEY_RECORDS, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "enrollment_history"
        private const val KEY_RECORDS = "records"
        private const val MAX_RECORDS = 50
    }
}
