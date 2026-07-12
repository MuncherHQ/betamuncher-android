package com.betamuncher.app.ui.screen.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.premium.PremiumFeatures
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsState(
    val notificationsEnabled: Boolean = true,
    val checkIntervalHours: Long = 12,
    val crowdsourceEnabled: Boolean = false,
    val inAppEnrollmentEnabled: Boolean = false,
    val autoEnrollEnabled: Boolean = false,
    val crashReportingEnabled: Boolean = false,
    val analyticsEnabled: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val syncScheduler: SyncScheduler,
    private val analyticsManager: AnalyticsManager,
    private val premiumFeatures: PremiumFeatures,
    private val sessionRepository: SessionRepository,
) : ViewModel() {

    val isProBuild: Boolean = premiumFeatures.isProBuild

    /** Clears the login session (cookie store + WebView cookies). Navigation is handled by the caller. */
    fun logout(onComplete: () -> Unit) {
        viewModelScope.launch {
            sessionRepository.logout()
            onComplete()
        }
    }

    fun restorePurchases() {
        viewModelScope.launch {
            premiumFeatures.restorePurchases(notifyUser = true)
        }
    }

    val billingMessages = premiumFeatures.billingMessages

    val state = context.settingsDataStore.data
        .map { prefs ->
            SettingsState(
                notificationsEnabled = prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: true,
                checkIntervalHours = prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] ?: 12L,
                crowdsourceEnabled = prefs[PreferencesKeys.CROWDSOURCE_ENABLED] ?: false,
                inAppEnrollmentEnabled = prefs[PreferencesKeys.IN_APP_ENROLLMENT] ?: false,
                autoEnrollEnabled = prefs[PreferencesKeys.AUTO_ENROLL_ENABLED] ?: false,
                crashReportingEnabled = prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] ?: false,
                analyticsEnabled = prefs[PreferencesKeys.ANALYTICS_ENABLED] ?: false,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsState())

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] = enabled
            }
        }
    }

    fun setCrowdsourceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.CROWDSOURCE_ENABLED] = enabled
            }
        }
    }

    fun setCheckInterval(hours: Long) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] = hours
            }
            syncScheduler.schedulePeriodicSync(hours)
        }
    }

    fun setInAppEnrollmentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.IN_APP_ENROLLMENT] = enabled
            }
        }
    }

    fun setAutoEnrollEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.AUTO_ENROLL_ENABLED] = enabled
            }
        }
    }

    fun setCrashReportingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] = enabled
            }
        }
    }

    fun setAnalyticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.ANALYTICS_ENABLED] = enabled
            }
            analyticsManager.setAnalyticsEnabled(enabled)
        }
    }
}
