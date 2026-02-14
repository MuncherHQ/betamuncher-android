package com.betamuncher.app.util

import android.content.Context
import com.posthog.PostHog
import dagger.hilt.android.qualifiers.ApplicationContext
import io.sentry.Breadcrumb
import io.sentry.Sentry
import io.sentry.SentryLevel
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnalyticsManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun capture(event: String, properties: Map<String, Any>? = null) {
        try {
            if (PostHog.isOptOut()) return
            if (properties != null) {
                PostHog.capture(event, properties = properties)
            } else {
                PostHog.capture(event)
            }
        } catch (_: Exception) {
            // PostHog not initialized, ignore
        }
    }

    fun screen(screenName: String, properties: Map<String, Any>? = null) {
        try {
            if (PostHog.isOptOut()) return
            PostHog.screen(screenName, properties = properties)
        } catch (_: Exception) {
            // PostHog not initialized, ignore
        }
    }

    fun addBreadcrumb(message: String, category: String = "app") {
        if (Sentry.isEnabled()) {
            val breadcrumb = Breadcrumb().apply {
                this.message = message
                this.category = category
                this.level = SentryLevel.INFO
            }
            Sentry.addBreadcrumb(breadcrumb)
        }
    }

    fun setAnalyticsEnabled(enabled: Boolean) {
        try {
            if (enabled) {
                PostHog.optIn()
            } else {
                PostHog.optOut()
            }
        } catch (_: Exception) {
            // PostHog not initialized, ignore
        }
    }
}
