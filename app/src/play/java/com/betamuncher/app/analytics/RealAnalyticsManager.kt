package com.betamuncher.app.analytics

import android.content.Context
import com.betamuncher.app.util.AnalyticsManager
// App-module BuildConfig: SENTRY_DSN / POSTHOG_API_KEY are declared on the *play* flavor
// only, so the F-Droid APK never carries the keys.
import com.betamuncher.app.BuildConfig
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
 * Play-flavor analytics: Sentry (crash reporting) + PostHog (product analytics). This class
 * is the only place that references the analytics SDKs, and it is compiled solely into the
 * play flavor so the F-Droid APK never links them. SDKs skip init when their keys are blank.
 *
 * **Neither SDK is initialized until the user has granted the matching consent.** Initializing
 * eagerly and filtering afterwards is not sufficient: `SentryAndroid.init` starts a session
 * (device model, OS, release, install id) and PostHog's setup performs a remote-config /
 * feature-flag fetch — both leave the device before any preference has been read, and
 * `beforeSend`/`optOut` only suppress *events*, not those envelopes. So `initialize()`
 * deliberately touches nothing; [setConsent] is what arms each SDK, and revoking consent
 * closes Sentry again.
 */
@Singleton
class RealAnalyticsManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : AnalyticsManager {

    // Default to DISABLED until preferences confirm opt-in — prevents any telemetry from
    // leaking during the startup window. Gates Sentry's beforeSend callback as a second layer
    // behind the lazy init below.
    @Volatile
    private var crashReportingEnabled = false

    override val canReportCrashes: Boolean = BuildConfig.SENTRY_DSN.isNotBlank()

    override val canCaptureAnalytics: Boolean = BuildConfig.POSTHOG_API_KEY.isNotBlank()

    private var sentryStarted = false
    private var postHogStarted = false

    /**
     * Intentionally a no-op with respect to the SDKs. Kept so the application class has a single
     * lifecycle hook, but nothing may be initialized here — consent has not been read yet.
     */
    override fun initialize() = Unit

    @Synchronized
    override fun setConsent(crashReporting: Boolean, analytics: Boolean) {
        crashReportingEnabled = crashReporting
        applyCrashReportingConsent(crashReporting)
        applyAnalyticsConsent(analytics)
    }

    /** Starts Sentry on first opt-in; shuts it down (ending the session) on opt-out. */
    private fun applyCrashReportingConsent(enabled: Boolean) {
        if (enabled) {
            initSentry()
            return
        }
        if (!sentryStarted) return
        sentryStarted = false
        try {
            Sentry.close()
        } catch (_: Exception) {
            // Never let telemetry teardown crash the app.
        }
    }

    /** Starts PostHog on first opt-in; otherwise leaves it uninitialized and silent. */
    private fun applyAnalyticsConsent(enabled: Boolean) {
        if (enabled) initPostHog()
        if (postHogStarted) setAnalyticsEnabled(enabled)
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

    /** Only ever reached with crash-reporting consent granted. Blank DSN still means no init. */
    private fun initSentry() {
        if (sentryStarted) return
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
            // Sessions and activity-lifecycle spans are envelopes that bypass beforeSend. They
            // are only acceptable because this init happens after consent; keep them explicit so
            // the coupling is visible if the init is ever moved earlier again.
            options.isEnableAutoSessionTracking = true
            options.isEnableAutoActivityLifecycleTracing = false
        }
        sentryStarted = true
    }

    /** Only ever reached with analytics consent granted. Blank key still means no init. */
    private fun initPostHog() {
        if (postHogStarted) return
        val apiKey = BuildConfig.POSTHOG_API_KEY
        if (apiKey.isBlank()) return

        val config = PostHogAndroidConfig(apiKey, host = "https://us.i.posthog.com").apply {
            captureApplicationLifecycleEvents = true
            captureDeepLinks = false
            // PostHog 4 turned surveys on by default. The consent copy covers anonymous usage
            // events only, so keep them off.
            surveys = false
            debug = BuildConfig.DEBUG
            // Belt and braces: even though setup only runs post-consent, start opted out so
            // nothing is captured between setup() and the optIn() call below.
            optOut = true
        }
        PostHogAndroid.setup(context, config)
        postHogStarted = true
    }
}
