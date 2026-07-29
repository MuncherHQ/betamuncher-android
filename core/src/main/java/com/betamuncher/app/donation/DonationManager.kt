package com.betamuncher.app.donation

import android.app.Activity
import kotlinx.coroutines.flow.Flow

/**
 * Voluntary one-time contributions to the project. BetaMuncher has no paid tier — every feature is
 * available in every build — so nothing here gates functionality, and no caller should branch on it.
 *
 * SDK-free by construction, exactly like [com.betamuncher.app.util.AnalyticsManager]: the F-Droid
 * build binds [NoOpDonationManager] and never links Google Play Billing, which would otherwise be a
 * non-free dependency. The Play build binds `PlayDonationManager` from `app/src/play`. See ADR-0012.
 */
interface DonationManager {

    /**
     * Purchasable tip tiers, or empty when in-app tipping is unavailable — the F-Droid build, a
     * Play build whose products are not configured, or a device with no Play Store. The UI shows
     * the in-app section only when this is non-empty, so an empty list is a normal state and never
     * an error.
     */
    val tiers: Flow<List<DonationTier>>

    /** User-visible results of a tip attempt (thanks, cancellation, failure). */
    val messages: Flow<String>

    /** Launches the platform purchase flow for [tierId]. No-op when tipping is unavailable. */
    suspend fun donate(activity: Activity, tierId: String)
}

/**
 * @param id the platform product id
 * @param price already localized and currency-formatted by the platform — never format this
 *   yourself, and never assume a currency
 */
data class DonationTier(
    val id: String,
    val name: String,
    val price: String,
)

/**
 * External funding links, shown in every build.
 *
 * These are the only donation route the F-Droid build has, and the only one that works if Play
 * Billing is unavailable.
 */
object DonationLinks {
    // TODO: replace <TODO> with the real handles before release. Left as placeholders rather than
    // guessed so a wrong URL cannot ship silently; the Settings section hides any link still
    // containing the placeholder.
    const val GITHUB_SPONSORS = "https://github.com/sponsors/<TODO>"
    const val KO_FI = "https://ko-fi.com/<TODO>"

    /** A link is shown only once its placeholder has been filled in. */
    fun isConfigured(url: String): Boolean = !url.contains("<TODO>")
}
