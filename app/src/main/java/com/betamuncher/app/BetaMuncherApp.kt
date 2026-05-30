package com.betamuncher.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.util.NotificationHelper
import com.betamuncher.app.premium.PremiumFeatures
import com.betamuncher.core.BuildConfig
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import dagger.hilt.android.HiltAndroidApp
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class BetaMuncherApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var premiumFeatures: PremiumFeatures

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Default to DISABLED until preferences confirm opt-in.
    // This prevents any telemetry from leaking during the startup window.
    @Volatile
    private var crashReportingEnabled = false

    @Volatile
    private var analyticsEnabled = false

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        notificationHelper.createChannel()
        initSentry()
        initPostHog()
        loadPreferencesAndObserve()
        appScope.launch { premiumFeatures.initialize() }
    }

    private fun loadPreferencesAndObserve() {
        appScope.launch {
            // First emission: apply stored preferences before any events can leak
            val initialPrefs = settingsDataStore.data.first()
            val consentCompleted = initialPrefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false
            val crashEnabled = consentCompleted &&
                (initialPrefs[PreferencesKeys.CRASH_REPORTING_ENABLED] ?: false)
            val analytEnabled = consentCompleted &&
                (initialPrefs[PreferencesKeys.ANALYTICS_ENABLED] ?: false)

            crashReportingEnabled = crashEnabled
            analyticsEnabled = analytEnabled
            try {
                if (analytEnabled) PostHog.optIn() else PostHog.optOut()
            } catch (_: Exception) { /* PostHog DSN blank */ }

            // Then observe ongoing changes
            settingsDataStore.data
                .map { prefs ->
                    val consentCompleted = prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false
                    Pair(
                        consentCompleted && (prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] ?: false),
                        consentCompleted && (prefs[PreferencesKeys.ANALYTICS_ENABLED] ?: false),
                    )
                }
                .collect { (crashEn, analytEn) ->
                    crashReportingEnabled = crashEn
                    analyticsEnabled = analytEn
                    try {
                        if (analytEn) PostHog.optIn() else PostHog.optOut()
                    } catch (_: Exception) { /* PostHog DSN blank */ }
                }
        }
    }

    private fun initSentry() {
        val dsn = BuildConfig.SENTRY_DSN
        if (dsn.isBlank()) return

        SentryAndroid.init(this) { options ->
            options.dsn = dsn
            options.isAnrEnabled = true
            options.environment = if (BuildConfig.DEBUG) "debug" else "production"

            options.beforeSend = SentryOptions.BeforeSendCallback { event, _ ->
                if (crashReportingEnabled) event else null
            }

            options.tracesSampleRate = 0.0
            options.sampleRate = 1.0
        }
    }

    private fun initPostHog() {
        val apiKey = BuildConfig.POSTHOG_API_KEY
        if (apiKey.isBlank()) return

        val config = PostHogAndroidConfig(apiKey, host = "https://us.i.posthog.com").apply {
            captureApplicationLifecycleEvents = true
            captureDeepLinks = false
            debug = BuildConfig.DEBUG
            // Start opted out — loadPreferencesAndObserve() will opt in if allowed
            optOut = true
        }

        PostHogAndroid.setup(this, config)
    }
}
