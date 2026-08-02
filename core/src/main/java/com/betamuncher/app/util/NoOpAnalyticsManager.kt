package com.betamuncher.app.util

import javax.inject.Inject

/**
 * F-Droid analytics implementation. Every method is a no-op and no analytics SDK is
 * referenced, so the F-Droid APK never links Sentry or PostHog. Bound in app/src/fdroid.
 */
class NoOpAnalyticsManager @Inject constructor() : AnalyticsManager
