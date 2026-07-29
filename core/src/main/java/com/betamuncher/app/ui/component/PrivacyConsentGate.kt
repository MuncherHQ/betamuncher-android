package com.betamuncher.app.ui.component

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.util.AnalyticsManager
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun PrivacyConsentGate(
    context: Context,
    analyticsManager: AnalyticsManager,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Hoist the flow with remember so the map operator isn't re-invoked on every recomposition.
    val consentFlow = remember(context) {
        context.settingsDataStore.data
            .map { prefs -> prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false }
    }
    val consentCompleted by consentFlow.collectAsStateWithLifecycle(initialValue = false)

    if (!consentCompleted) {
        PrivacyConsentDialog(
            onAccept = { crashReporting, analytics, crowdsource ->
                scope.launch {
                    context.settingsDataStore.edit { prefs ->
                        prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] = true
                        prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] = crashReporting
                        prefs[PreferencesKeys.ANALYTICS_ENABLED] = analytics
                        prefs[PreferencesKeys.CROWDSOURCE_ENABLED] = crowdsource
                    }
                    analyticsManager.setConsent(crashReporting, analytics)
                }
            },
        )
    } else {
        content()
    }
}
