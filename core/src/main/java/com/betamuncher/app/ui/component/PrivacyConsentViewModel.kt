package com.betamuncher.app.ui.component

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.util.AnalyticsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Where the first-run privacy choice stands.
 *
 * [LOADING] is a state of its own, not another word for [REQUIRED]: it covers the frames before the
 * settings store has been read. Folding it into "not yet consented" put the first-run question on
 * screen for a frame or two at every cold start, even for users who answered it long ago.
 */
enum class PrivacyConsentState {
    LOADING,
    REQUIRED,
    COMPLETED,
}

/**
 * State holder for [PrivacyConsentGate].
 *
 * Reads the Hilt-provided settings store rather than the `Context.settingsDataStore` delegate, for
 * the reason AppModule gives: the delegate caches one instance per process, which outlives the
 * Context it was built from and makes anything using it directly untestable. Being a ViewModel
 * also keeps the accept write out of the composition's scope, so it cannot be cancelled by the
 * very recomposition it triggers, and keeps the answer across configuration changes, so a rotation
 * does not drop the whole app back into [PrivacyConsentState.LOADING].
 */
@HiltViewModel
class PrivacyConsentViewModel @Inject constructor(
    private val settingsDataStore: DataStore<Preferences>,
    private val analyticsManager: AnalyticsManager,
) : ViewModel() {

    /** Which telemetry opt-ins this build can honour; setup shows only those. */
    val canReportCrashes: Boolean = analyticsManager.canReportCrashes
    val canCaptureAnalytics: Boolean = analyticsManager.canCaptureAnalytics

    val state: StateFlow<PrivacyConsentState> = settingsDataStore.data
        .map { prefs ->
            if (prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] == true) PrivacyConsentState.COMPLETED else PrivacyConsentState.REQUIRED
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PrivacyConsentState.LOADING)

    /** True once setup has been answered in this run of the app, false for an answer read from disk. */
    var setupJustFinished: Boolean = false
        private set

    fun accept(choices: SetupChoices) {
        setupJustFinished = true
        viewModelScope.launch {
            // A choice the build cannot honour is never recorded as a yes, so an opt-in the user
            // was not shown cannot take effect in a later build that gains the capability.
            val crash = choices.crashReporting && canReportCrashes
            val usage = choices.analytics && canCaptureAnalytics
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = true
                prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] = crash
                prefs[PreferencesKeys.ANALYTICS_ENABLED] = usage
                prefs[PreferencesKeys.CROWDSOURCE_ENABLED] = choices.crowdsource
                prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] = choices.notifications
            }
            analyticsManager.setConsent(crash, usage)
        }
    }
}
