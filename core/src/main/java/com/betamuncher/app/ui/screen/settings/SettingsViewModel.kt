package com.betamuncher.app.ui.screen.settings

import android.app.Activity
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.PreferenceDefaults
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.donation.DonationLink
import com.betamuncher.app.donation.DonationManager
import com.betamuncher.app.donation.DonationTier
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.DeviceDataDeletionScheduler
import com.betamuncher.app.worker.DeviceDataDeletionStatus
import com.betamuncher.app.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsState(
    val notificationsEnabled: Boolean = PreferenceDefaults.NOTIFICATIONS_ENABLED,
    val checkIntervalHours: Long = PreferenceDefaults.CHECK_INTERVAL_HOURS,
    val crowdsourceEnabled: Boolean = false,
    val inAppEnrollmentEnabled: Boolean = PreferenceDefaults.IN_APP_ENROLLMENT,
    val autoEnrollEnabled: Boolean = false,
    val crashReportingEnabled: Boolean = false,
    val analyticsEnabled: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    // Injected rather than reached for via `context.settingsDataStore`: the delegate caches a
    // single instance per process, which goes stale across Robolectric tests and makes this
    // ViewModel untestable. Production still gets the same store (see AppModule).
    private val settingsDataStore: DataStore<Preferences>,
    private val syncScheduler: SyncScheduler,
    private val analyticsManager: AnalyticsManager,
    private val donationManager: DonationManager,
    private val sessionRepository: SessionRepository,
    private val deviceDataDeletionScheduler: DeviceDataDeletionScheduler,
) : ViewModel() {

    /**
     * Tip tiers offered by the current build. Empty on F-Droid, and on any Play build whose products
     * are not configured — in which case Settings shows no support section at all, since the Play
     * build has no external links to fall back to either.
     */
    val donationTiers: StateFlow<List<DonationTier>> = donationManager.tiers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Funding links this build may show: the two external destinations on F-Droid, none on Play.
     *
     * A plain property rather than a flow — the channel an APK was built for cannot change while it
     * runs. See ADR-0014 for why the Play build has none.
     */
    val externalLinks: List<DonationLink> = donationManager.externalLinks

    val donationMessages = donationManager.messages

    /**
     * Telemetry opt-ins this build can honour. Like [externalLinks], fixed for the life of the
     * APK. Settings omits a switch whose capability is absent, and the Privacy section entirely
     * when both are.
     */
    val canReportCrashes: Boolean = analyticsManager.canReportCrashes
    val canCaptureAnalytics: Boolean = analyticsManager.canCaptureAnalytics

    private val _showDeleteSharedDataPrompt = MutableStateFlow(false)

    /**
     * True while the user is being asked whether turning crowdsourcing off should also erase what
     * was already shared. Only ever raised on an on → off transition that had something to erase.
     */
    val showDeleteSharedDataPrompt: StateFlow<Boolean> = _showDeleteSharedDataPrompt.asStateFlow()

    /**
     * Clears the login session (cookie store + WebView cookies) and stops background checks.
     * Navigation is handled by the caller.
     *
     * The periodic sync is cancelled first: without a session it has nothing to check, and left
     * running it would read a deliberate sign-out as an expired session and post the "sign in
     * again" reminder. Home schedules it again after the next login.
     */
    fun logout(onComplete: () -> Unit) {
        viewModelScope.launch {
            syncScheduler.cancelPeriodicSync()
            // Watches are device-local, but permission to join must not carry to the next account.
            settingsDataStore.edit { it[PreferencesKeys.AUTO_ENROLL_ENABLED] = false }
            sessionRepository.logout()
            onComplete()
        }
    }

    fun donate(activity: Activity, tierId: String) {
        viewModelScope.launch {
            donationManager.donate(activity, tierId)
            analyticsManager.capture("donation_flow_launched", mapOf("tier" to tierId))
        }
    }

    val state = settingsDataStore.data
        .map { prefs ->
            SettingsState(
                notificationsEnabled = prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: PreferenceDefaults.NOTIFICATIONS_ENABLED,
                checkIntervalHours = prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] ?: PreferenceDefaults.CHECK_INTERVAL_HOURS,
                crowdsourceEnabled = prefs[PreferencesKeys.CROWDSOURCE_ENABLED] ?: false,
                inAppEnrollmentEnabled = prefs[PreferencesKeys.IN_APP_ENROLLMENT] ?: PreferenceDefaults.IN_APP_ENROLLMENT,
                autoEnrollEnabled = prefs[PreferencesKeys.AUTO_ENROLL_ENABLED] ?: false,
                crashReportingEnabled = prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] ?: false,
                analyticsEnabled = prefs[PreferencesKeys.ANALYTICS_ENABLED] ?: false,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsState())

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] = enabled
            }
        }
    }

    /**
     * Applies the crowdsource preference, then — only when switching off — offers to erase the
     * data already shared.
     *
     * The preference write happens first and unconditionally: whatever the user decides about past
     * data (and whether that deletion later succeeds), sharing stops now.
     */
    fun setCrowdsourceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val hadSharedData = !enabled && hasPlausiblySharedData()

            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.CROWDSOURCE_ENABLED] = enabled
            }

            if (hadSharedData) {
                _showDeleteSharedDataPrompt.value = true
            }
        }
    }

    /**
     * Cheap, offline test for "is there plausibly anything on the server to delete?".
     *
     * Uploads only ever happen once consent is completed *and* crowdsourcing is on (see
     * `BetaSyncWorker`), so if either was never true there is nothing to offer to delete and the
     * dialog would just be noise. Deliberately no network call — asking the server would leak a
     * request from a user who is in the middle of opting out.
     */
    private suspend fun hasPlausiblySharedData(): Boolean {
        val prefs = settingsDataStore.data.first()
        val consentCompleted = prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false
        val wasEnabled = prefs[PreferencesKeys.CROWDSOURCE_ENABLED] ?: false
        return consentCompleted && wasEnabled
    }

    /** User chose to also erase previously shared data. */
    fun confirmDeleteSharedData() {
        _showDeleteSharedDataPrompt.value = false
        deviceDataDeletionScheduler.requestDeletion()
    }

    /** User chose to keep previously shared data. Dismissing the dialog lands here too. */
    fun dismissDeleteSharedDataPrompt() {
        _showDeleteSharedDataPrompt.value = false
    }

    /**
     * Progress of a requested deletion of previously shared data, shown under the crowdsource
     * toggle. Uploads are refused until a started deletion lands, so one that stalls has to be
     * visible — otherwise sharing just silently stops working.
     *
     * Its own flow rather than a field of [state], so the toggles never wait on WorkManager.
     */
    val deviceDataDeletionStatus: StateFlow<DeviceDataDeletionStatus> = deviceDataDeletionScheduler.observeStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DeviceDataDeletionStatus.NONE)

    /** User asked to try a stalled deletion again. */
    fun retryDeviceDataDeletion() {
        deviceDataDeletionScheduler.requestDeletion()
    }

    fun setCheckInterval(hours: Long) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] = hours
            }
            syncScheduler.schedulePeriodicSync(hours)
        }
    }

    fun setInAppEnrollmentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.IN_APP_ENROLLMENT] = enabled
            }
        }
    }

    fun setAutoEnrollEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.AUTO_ENROLL_ENABLED] = enabled
            }
        }
    }

    fun setCrashReportingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] = enabled
            }
        }
    }

    fun setAnalyticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.ANALYTICS_ENABLED] = enabled
            }
            analyticsManager.setAnalyticsEnabled(enabled)
        }
    }
}
