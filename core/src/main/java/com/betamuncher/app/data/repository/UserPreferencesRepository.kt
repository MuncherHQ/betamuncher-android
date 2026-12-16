package com.betamuncher.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.betamuncher.app.data.local.PreferenceDefaults
import com.betamuncher.app.data.local.PreferencesKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read/write access to the user's home-screen preferences (sort, view mode, check interval,
 * in-app enrollment). Keeps DataStore access out of the ViewModel layer.
 */
@Singleton
class UserPreferencesRepository @Inject constructor(
    // Injected rather than reached for via the `Context.settingsDataStore` delegate, which caches
    // one instance per process and so outlives the Context it was built from — the reason anything
    // depending on it directly is untestable under Robolectric. Same store in production.
    private val settingsDataStore: DataStore<Preferences>,
) {

    data class HomePreferences(val sortOption: String?, val viewMode: String?, val checkIntervalHours: Long)

    /** One-shot read of the preferences needed to initialize the home screen. */
    suspend fun getHomePreferences(): HomePreferences {
        val prefs = settingsDataStore.data.first()
        return HomePreferences(
            sortOption = prefs[PreferencesKeys.SORT_OPTION],
            viewMode = prefs[PreferencesKeys.VIEW_MODE],
            checkIntervalHours = prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] ?: PreferenceDefaults.CHECK_INTERVAL_HOURS,
        )
    }

    val inAppEnrollmentEnabled: Flow<Boolean> = settingsDataStore.data
        .map { it[PreferencesKeys.IN_APP_ENROLLMENT] ?: PreferenceDefaults.IN_APP_ENROLLMENT }

    val notificationsEnabled: Flow<Boolean> = settingsDataStore.data
        .map { it[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: PreferenceDefaults.NOTIFICATIONS_ENABLED }

    suspend fun setSortOption(option: String) {
        settingsDataStore.edit { it[PreferencesKeys.SORT_OPTION] = option }
    }

    suspend fun setViewMode(mode: String) {
        settingsDataStore.edit { it[PreferencesKeys.VIEW_MODE] = mode }
    }
}
