package com.betamuncher.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

val Context.settingsDataStore by preferencesDataStore(name = "settings")

object PreferencesKeys {
    val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
    val CHECK_INTERVAL_HOURS = longPreferencesKey("check_interval_hours")
    val CROWDSOURCE_ENABLED = booleanPreferencesKey("crowdsource_enabled")
    val DEVICE_DATA_DELETION_PENDING = booleanPreferencesKey("device_data_deletion_pending")
    val SORT_OPTION = stringPreferencesKey("sort_option")
    val VIEW_MODE = stringPreferencesKey("view_mode")
    val IN_APP_ENROLLMENT = booleanPreferencesKey("in_app_enrollment")
    val CRASH_REPORTING_ENABLED = booleanPreferencesKey("crash_reporting_enabled")
    val ANALYTICS_ENABLED = booleanPreferencesKey("analytics_enabled")
    val PRIVACY_CONSENT_COMPLETED = booleanPreferencesKey("privacy_consent_completed")
    val AUTO_ENROLL_ENABLED = booleanPreferencesKey("auto_enroll_enabled")
}
