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
 * State holder for [PrivacyConsentGate].
 *
 * Reads the Hilt-provided settings store rather than the `Context.settingsDataStore` delegate, for
 * the reason AppModule gives: the delegate caches one instance per process, which outlives the
 * Context it was built from and makes anything using it directly untestable. Being a ViewModel
 * also keeps the accept write out of the composition's scope, so it cannot be cancelled by the
 * very recomposition it triggers.
 */
@HiltViewModel
class PrivacyConsentViewModel @Inject constructor(
    private val settingsDataStore: DataStore<Preferences>,
    private val analyticsManager: AnalyticsManager,
) : ViewModel() {

    val consentCompleted: StateFlow<Boolean> = settingsDataStore.data
        .map { prefs -> prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun accept(crashReporting: Boolean, analytics: Boolean, crowdsource: Boolean) {
        viewModelScope.launch {
            settingsDataStore.edit { prefs ->
                prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = true
                prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] = crashReporting
                prefs[PreferencesKeys.ANALYTICS_ENABLED] = analytics
                prefs[PreferencesKeys.CROWDSOURCE_ENABLED] = crowdsource
            }
            analyticsManager.setConsent(crashReporting, analytics)
        }
    }
}
