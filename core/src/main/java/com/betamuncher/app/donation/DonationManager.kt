package com.betamuncher.app.donation

import android.app.Activity
import kotlinx.coroutines.flow.Flow

/**
 * Voluntary one-time contributions to the project. BetaMuncher has no paid tier — every feature is
 * available in every build — so nothing here gates functionality, and no caller should branch on it.
 *
 * SDK-free by construction, exactly like [com.betamuncher.app.util.AnalyticsManager]: the F-Droid
 * build binds [ExternalLinksDonationManager] and never links Google Play Billing, which would
 * otherwise be a non-free dependency. The Play build binds `PlayDonationManager` from
 * `app/src/play`. See ADR-0012.
 */
interface DonationManager {

    /**
     * Purchasable tip tiers, or empty when in-app tipping is unavailable — the F-Droid build, a
     * Play build whose products are not configured, or a device with no Play Store. The UI shows
     * the in-app section only when this is non-empty, so an empty list is a normal state and never
     * an error.
     */
    val tiers: Flow<List<DonationTier>>

    /**
     * Funding links this build may show, or empty when it may not.
     *
     * Empty on the Play build. Play's Payments policy exempts only *tax-exempt* donations, and a
     * voluntary tip to a developer is not one — being open source does not qualify either. Linking
     * out to Sponsors or Ko-fi from a Play build is the anti-steering violation that got a
     * comparable F-Droid+Play app rejected. See ADR-0014.
     *
     * Static per build rather than a [Flow]: which channel the APK was built for cannot change at
     * runtime.
     */
    val externalLinks: List<DonationLink>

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
 * A funding destination outside the app.
 *
 * Carries only *which* link this is, never its label or icon: presentation stays in
 * `SettingsScreen` so the strings stay in `res` and remain translatable. The URLs themselves live
 * in `app/src/fdroid` and are deliberately absent from the Play build — see ADR-0014.
 */
data class DonationLink(
    val kind: Kind,
    val url: String,
) {
    enum class Kind { GITHUB_SPONSORS, KO_FI }
}
