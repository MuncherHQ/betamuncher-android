package com.betamuncher.app.donation

import android.app.Activity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * F-Droid binding. Reports no tip tiers, so Settings falls back to the external links alone.
 *
 * This is what keeps Google Play Billing off the F-Droid classpath entirely — enforced by
 * `:app:verifyFdroidFlavorIsClean`, not just by convention.
 */
class NoOpDonationManager @Inject constructor() : DonationManager {

    override val tiers: Flow<List<DonationTier>> = flowOf(emptyList())

    override val messages: Flow<String> = emptyFlow()

    override suspend fun donate(activity: Activity, tierId: String) = Unit
}
