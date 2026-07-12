package com.betamuncher.app.util

/**
 * Analytics/crash-reporting contract. Kept free of any SDK types so the free flavor can
 * bind a no-op implementation and never link Sentry/PostHog (an F-Droid anti-feature).
 *
 * - Free flavor  → [NoOpAnalyticsManager] (bound in app/src/free)
 * - Pro  flavor  → RealAnalyticsManager  (bound in app/src/pro, links the SDKs)
 *
 * All methods have no-op defaults so the free binding is trivial.
 */
interface AnalyticsManager {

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
