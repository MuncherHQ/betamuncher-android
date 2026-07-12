package com.betamuncher.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.settingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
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
    @ApplicationContext private val context: Context,
) {

    data class HomePreferences(
        val sortOption: String?,
        val viewMode: String?,
        val checkIntervalHours: Long,
    )

    /** One-shot read of the preferences needed to initialize the home screen. */
    suspend fun getHomePreferences(): HomePreferences {
        val prefs = context.settingsDataStore.data.first()
        return HomePreferences(
            sortOption = prefs[PreferencesKeys.SORT_OPTION],
            viewMode = prefs[PreferencesKeys.VIEW_MODE],
            checkIntervalHours = prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] ?: DEFAULT_INTERVAL_HOURS,
        )
    }

    val inAppEnrollmentEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { it[PreferencesKeys.IN_APP_ENROLLMENT] ?: false }

    val notificationsEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { it[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: true }

    suspend fun setSortOption(option: String) {
        context.settingsDataStore.edit { it[PreferencesKeys.SORT_OPTION] = option }
    }

    suspend fun setViewMode(mode: String) {
        context.settingsDataStore.edit { it[PreferencesKeys.VIEW_MODE] = mode }
    }

    companion object {
        private const val DEFAULT_INTERVAL_HOURS = 12L
    }
}
