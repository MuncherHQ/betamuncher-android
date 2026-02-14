package com.betamuncher.app.premium

import android.app.Activity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Interface for premium features. The free build uses [NoOpPremiumFeatures].
 * The Play Store build uses PremiumFeaturesImpl from the premium module.
 */
interface PremiumFeatures {

    /** Whether the user has an active premium subscription */
    val isPremium: Flow<Boolean>

    /** Auto-enroll in a beta when a slot opens */
    suspend fun autoEnroll(packageName: String): Result<Unit>

    /** Add app to monitored wishlist */
    suspend fun addToWishlist(packageName: String)

    /** Remove app from monitored wishlist */
    suspend fun removeFromWishlist(packageName: String)

    /** Get all wishlisted app package names */
    fun getWishlist(): Flow<List<String>>

    /** Schedule notifications for beta slot availability */
    suspend fun scheduleSlotNotification(packageName: String)

    /** Batch enroll in multiple betas at once */
    suspend fun batchEnroll(packageNames: List<String>): Map<String, Result<Unit>>

    /** Get enrollment history */
    fun getEnrollmentHistory(): Flow<List<EnrollmentRecord>>

    /** Launch the subscription purchase flow */
    suspend fun launchPurchaseFlow(activity: Activity)
}

data class EnrollmentRecord(
    val packageName: String,
    val appName: String,
    val enrolledAt: Instant,
    val status: EnrollmentStatus,
)

enum class EnrollmentStatus { ENROLLED, LEFT, EXPIRED }

class PremiumRequiredException : Exception("This feature requires BetaMuncher Pro")
