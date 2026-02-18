package com.betamuncher.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.core.BuildConfig
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import dagger.hilt.android.HiltAndroidApp
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@HiltAndroidApp
class BetaMuncherApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        initSentry()
        initPostHog()
    }

    private fun initSentry() {
        val dsn = BuildConfig.SENTRY_DSN
        if (dsn.isBlank()) return

        SentryAndroid.init(this) { options ->
            options.dsn = dsn
            options.isAnrEnabled = true
            options.environment = if (BuildConfig.DEBUG) "debug" else "production"

            options.beforeSend = SentryOptions.BeforeSendCallback { event, _ ->
                val enabled = runBlocking {
                    settingsDataStore.data
                        .map { prefs -> prefs[PreferencesKeys.CRASH_REPORTING_ENABLED] ?: true }
                        .first()
                }
                if (enabled) event else null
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
        }

        PostHogAndroid.setup(this, config)

        val analyticsEnabled = runBlocking {
            settingsDataStore.data
                .map { prefs -> prefs[PreferencesKeys.ANALYTICS_ENABLED] ?: true }
                .first()
        }
        if (!analyticsEnabled) {
            PostHog.optOut()
        }
    }
}
