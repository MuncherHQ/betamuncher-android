package com.betamuncher.app.analytics

import android.content.Context
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.core.BuildConfig
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import io.sentry.Breadcrumb
import io.sentry.Sentry
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pro-flavor analytics: Sentry (crash reporting) + PostHog (product analytics). This class
 * is the only place that references the analytics SDKs, and it is compiled solely into the
 * pro flavor so the free APK never links them. SDKs skip init when their keys are blank.
 */
@Singleton
class RealAnalyticsManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : AnalyticsManager {

    // Default to DISABLED until preferences confirm opt-in — prevents any telemetry from
    // leaking during the startup window. Gates Sentry's beforeSend callback.
    @Volatile
    private var crashReportingEnabled = false

    override fun initialize() {
        initSentry()
        initPostHog()
    }

    override fun setConsent(crashReporting: Boolean, analytics: Boolean) {
        crashReportingEnabled = crashReporting
        setAnalyticsEnabled(analytics)
    }

    override fun capture(event: String, properties: Map<String, Any>?) {
        try {
            if (PostHog.isOptOut()) return
            if (properties != null) {
                PostHog.capture(event, properties = properties)
            } else {
                PostHog.capture(event)
            }
        } catch (_: Exception) {
            // PostHog not initialized (blank key) — ignore.
        }
    }

    override fun screen(screenName: String, properties: Map<String, Any>?) {
        try {
            if (PostHog.isOptOut()) return
            PostHog.screen(screenName, properties = properties)
        } catch (_: Exception) {
            // PostHog not initialized — ignore.
        }
    }

    override fun addBreadcrumb(message: String, category: String) {
        if (Sentry.isEnabled()) {
            val breadcrumb = Breadcrumb().apply {
                this.message = message
                this.category = category
                this.level = SentryLevel.INFO
            }
            Sentry.addBreadcrumb(breadcrumb)
        }
    }

    override fun setAnalyticsEnabled(enabled: Boolean) {
        try {
            if (enabled) PostHog.optIn() else PostHog.optOut()
        } catch (_: Exception) {
            // PostHog not initialized — ignore.
        }
    }

    private fun initSentry() {
        val dsn = BuildConfig.SENTRY_DSN
        if (dsn.isBlank()) return

        SentryAndroid.init(context) { options ->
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
            // Start opted out — setConsent() opts in only if the user allowed analytics.
            optOut = true
        }
        PostHogAndroid.setup(context, config)
    }
}
