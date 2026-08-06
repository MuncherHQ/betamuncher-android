package com.betamuncher.app.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * The play.google.com URLs the UI sends users to.
 *
 * Deliberately confined to outbound navigation. `BetaChecker` and `BetaEnrollmentService` build the
 * same testing URL for their own HTTP calls, but those are part of a scraping contract covered by
 * the ADRs — sharing a constant across the two would make a UI tweak look like a safe way to change
 * what gets scraped.
 */
object PlayStoreUrls {
    /** The beta programme ("testing") page for [packageName]. */
    fun testing(packageName: String): String = "https://play.google.com/apps/testing/$packageName"

    /** The web store listing for [packageName]. */
    fun storeListing(packageName: String): String = "https://play.google.com/store/apps/details?id=$packageName"

    /** The Play app's own deep link to [packageName]'s listing. */
    fun marketDetails(packageName: String): String = "market://details?id=$packageName"
}

/** Opens [packageName]'s beta programme page, where the user can join or leave. */
fun Context.openBetaEnrollment(packageName: String) {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PlayStoreUrls.testing(packageName))))
}

/**
 * Opens [packageName]'s store listing, preferring the Play app and falling back to the web.
 *
 * The fallback is not hypothetical — the `market://` scheme resolves to nothing on a device without
 * Play Store installed, and an unhandled [ActivityNotFoundException] there crashes the app on what
 * is a plain row tap.
 */
fun Context.openPlayStoreListing(packageName: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PlayStoreUrls.marketDetails(packageName))))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PlayStoreUrls.storeListing(packageName))))
    }
}
