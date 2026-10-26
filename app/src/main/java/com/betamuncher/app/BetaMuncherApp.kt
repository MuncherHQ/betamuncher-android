package com.betamuncher.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.data.remote.PlayHttpConstants
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.NotificationHelper
import com.betamuncher.app.worker.DeviceDataDeletionScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class BetaMuncherApp :
    Application(),
    Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var analyticsManager: AnalyticsManager

    @Inject
    lateinit var deviceDataDeletionScheduler: DeviceDataDeletionScheduler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Remembers the app context only; the Play User-Agent the last login persisted is read
        // lazily by the first request. Never loads the WebView provider.
        PlayHttpConstants.init(this)
        notificationHelper.createChannel()
        // Must not start any analytics SDK: consent has not been read yet, and Sentry/PostHog
        // both transmit on init (session envelope / remote-config fetch) regardless of any
        // event-level filter. The play implementation (RealAnalyticsManager) defers SDK startup to
        // setConsent() below; the fdroid binding links no SDK at all.
        analyticsManager.initialize()
        loadPreferencesAndObserve()
        resumePendingDeviceDataDeletion()
    }

    /**
     * A crowdsource deletion the worker gave up on keeps uploads blocked, and nothing else would
     * ever run it again — so every start re-queues it. Off the main thread: the check reads
     * DataStore, and enqueueing may be what initialises WorkManager.
     */
    private fun resumePendingDeviceDataDeletion() {
        appScope.launch(Dispatchers.IO) {
            deviceDataDeletionScheduler.resumeIfPending()
        }
    }

    private fun loadPreferencesAndObserve() {
        appScope.launch {
            // First emission: apply stored consent before any events can be captured.
            val initialPrefs = settingsDataStore.data.first()
            analyticsManager.setConsent(
                crashReporting = consentedFlag(initialPrefs, PreferencesKeys.CRASH_REPORTING_ENABLED),
                analytics = consentedFlag(initialPrefs, PreferencesKeys.ANALYTICS_ENABLED),
            )

            // Then observe ongoing changes.
            settingsDataStore.data
                .map { prefs ->
                    Pair(
                        consentedFlag(prefs, PreferencesKeys.CRASH_REPORTING_ENABLED),
                        consentedFlag(prefs, PreferencesKeys.ANALYTICS_ENABLED),
                    )
                }
                .collect { (crashEnabled, analyticsEnabled) ->
                    analyticsManager.setConsent(crashEnabled, analyticsEnabled)
                }
        }
    }

    /** A telemetry flag is only honored once the user has completed the privacy consent flow. */
    private fun consentedFlag(
        prefs: androidx.datastore.preferences.core.Preferences,
        key: androidx.datastore.preferences.core.Preferences.Key<Boolean>,
    ): Boolean {
        val consentCompleted = prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false
        return consentCompleted && (prefs[key] ?: false)
    }
}
