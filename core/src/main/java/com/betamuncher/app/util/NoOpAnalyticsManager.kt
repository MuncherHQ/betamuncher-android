package com.betamuncher.app.util

import javax.inject.Inject

/**
 * Free-flavor analytics implementation. Every method is a no-op and no analytics SDK is
 * referenced, so the free APK never links Sentry or PostHog. Bound in app/src/free.
 */
class NoOpAnalyticsManager @Inject constructor() : AnalyticsManager
