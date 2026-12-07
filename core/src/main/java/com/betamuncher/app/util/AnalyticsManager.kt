package com.betamuncher.app.util

/**
 * Analytics/crash-reporting contract. Kept free of any SDK types so the F-Droid flavor can
 * bind a no-op implementation and never link Sentry/PostHog (an F-Droid anti-feature).
 *
 * - `fdroid` flavor → [NoOpAnalyticsManager] (bound in app/src/fdroid)
 * - `play` flavor → RealAnalyticsManager (bound in app/src/play, links the SDKs)
 *
 * All methods have no-op defaults so the F-Droid binding is trivial.
 */
interface AnalyticsManager {

    /**
     * Whether this build can deliver crash reports at all: an SDK on the classpath *and* a
     * configured key. False on F-Droid and on any Play build without a DSN. The UI hides the
     * crash-reporting opt-in when false, so no user is offered a switch that does nothing.
     */
    val canReportCrashes: Boolean get() = false

    /** As [canReportCrashes], for product analytics. */
    val canCaptureAnalytics: Boolean get() = false

    /** Initialize the underlying SDKs. Called once from Application.onCreate(). */
    fun initialize() {}

    /**
     * Apply the user's privacy choices. [crashReporting] gates crash-report delivery,
     * [analytics] gates product-analytics capture.
     */
    fun setConsent(crashReporting: Boolean, analytics: Boolean) {}

    fun capture(event: String, properties: Map<String, Any>? = null) {}

    fun screen(screenName: String, properties: Map<String, Any>? = null) {}

    fun addBreadcrumb(message: String, category: String = "app") {}

    fun setAnalyticsEnabled(enabled: Boolean) {}
}
