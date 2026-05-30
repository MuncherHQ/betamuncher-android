package com.betamuncher.app.premium

import android.app.Activity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Free tier implementation. All premium operations are no-ops.
 * The UI checks [isPremium] to show/hide premium UI elements.
 */
class NoOpPremiumFeatures : PremiumFeatures {

    override val isProBuild: Boolean = false

    override val isPremium: Flow<Boolean> = flowOf(false)

    override val subscriptionPriceLabel: Flow<String?> = flowOf(null)

    override val billingMessages: Flow<String> = flowOf()

    override suspend fun autoEnroll(packageName: String): Result<Unit> =
        Result.failure(PremiumRequiredException())

    override suspend fun addToWishlist(packageName: String) = Unit

    override suspend fun removeFromWishlist(packageName: String) = Unit

    override fun getWishlist(): Flow<List<String>> = flowOf(emptyList())

    override suspend fun scheduleSlotNotification(packageName: String) = Unit

    override suspend fun batchEnroll(packageNames: List<String>): Map<String, Result<Unit>> =
        packageNames.associateWith { Result.failure(PremiumRequiredException()) }

    override fun getEnrollmentHistory(): Flow<List<EnrollmentRecord>> = flowOf(emptyList())

    override suspend fun launchPurchaseFlow(activity: Activity) {
        // Open Play Store listing or show "premium not available" message
    }

    override suspend fun initialize() = Unit

    override suspend fun restorePurchases(notifyUser: Boolean) = Unit
}
