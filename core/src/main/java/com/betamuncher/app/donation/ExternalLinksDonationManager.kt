package com.betamuncher.app.donation

import android.app.Activity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * F-Droid binding: funding links only, no in-app tipping.
 *
 * Named for what it does rather than what it lacks. It reports no tip tiers and [donate] is a no-op
 * — that is what keeps Google Play Billing off the F-Droid classpath entirely, enforced by
 * `:app:verifyFdroidFlavorIsClean` rather than by convention — but it is not a no-op overall: the
 * external links it serves are the F-Droid build's *only* funding route.
 *
 * [externalLinks] is supplied by the fdroid Hilt module rather than read from a constant here,
 * because the URLs live in `app/src/fdroid` and must stay unreachable from the Play build. See
 * ADR-0014.
 */
class ExternalLinksDonationManager(
    override val externalLinks: List<DonationLink>,
) : DonationManager {

    override val tiers: Flow<List<DonationTier>> = flowOf(emptyList())

    override val messages: Flow<String> = emptyFlow()

    override suspend fun donate(activity: Activity, tierId: String) = Unit
}
