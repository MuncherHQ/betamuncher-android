package com.betamuncher.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

val Context.settingsDataStore by preferencesDataStore(name = "settings")

object PreferencesKeys {
    val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")

    // Bookkeeping rather than a setting: true once the sign-in reminder for a lost session has
    // been posted, cleared by the next background sync that Google Play accepts.
    val SIGN_IN_REMINDER_POSTED = booleanPreferencesKey("sign_in_reminder_posted")

    val CHECK_INTERVAL_HOURS = longPreferencesKey("check_interval_hours")
    val CROWDSOURCE_ENABLED = booleanPreferencesKey("crowdsource_enabled")
    val DEVICE_DATA_DELETION_PENDING = booleanPreferencesKey("device_data_deletion_pending")

    // Bookkeeping: epoch ms of the last upload the backend accepted with an integrity token, and
    // the device id it was sent under (BackendSyncService). Both are cleared when the identity is
    // rotated; a different device id (e.g. after encrypted-store recovery) attests afresh.
    val SYNC_ATTESTED_AT = longPreferencesKey("sync_attested_at")
    val SYNC_ATTESTED_DEVICE_ID = stringPreferencesKey("sync_attested_device_id")
    val SORT_OPTION = stringPreferencesKey("sort_option")
    val VIEW_MODE = stringPreferencesKey("view_mode")
    val IN_APP_ENROLLMENT = booleanPreferencesKey("in_app_enrollment")
    val CRASH_REPORTING_ENABLED = booleanPreferencesKey("crash_reporting_enabled")
    val ANALYTICS_ENABLED = booleanPreferencesKey("analytics_enabled")
    val PRIVACY_CONSENT_COMPLETED = booleanPreferencesKey("privacy_consent_completed")
    val AUTO_ENROLL_ENABLED = booleanPreferencesKey("auto_enroll_enabled")
}

/**
 * What a preference reads as before the user has ever set it.
 *
 * The settings screen, the home screen, the scheduler and the background worker each read these
 * keys independently. Each used to carry its own literal default, and a default that differs
 * between readers shows the user one value while the app acts on another — so there is one copy,
 * here, next to the keys it belongs to.
 */
object PreferenceDefaults {
    /** Enroll and leave without opening the browser. Auto-enroll is separate and stays opt-in. */
    const val IN_APP_ENROLLMENT = true

    const val NOTIFICATIONS_ENABLED = true
    const val CHECK_INTERVAL_HOURS = 12L
}
