package com.betamuncher.app.data.remote

import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.util.AnalyticsManager
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Background enrollment: joins a beta on the user's behalf and records the result to
 * [EnrollmentHistoryStore].
 *
 * This is the unattended path used by `BetaSyncWorker` when auto-enroll is switched on. Foreground
 * enrollment stays in `HomeViewModel`, which needs per-package progress events.
 *
 * Rate-limit spacing is the caller's responsibility â€” see `BetaSyncWorker.autoEnrollSpaced`, which
 * derives its delay from [BetaEnrollmentService.MIN_ACTION_SPACING_MS] (ADR-0008: never hardcode a
 * second copy of that window). A rate-limited attempt retries once using the service's derived
 * backoff, since a concurrent manual action may consume the reserved window.
 */
@Singleton
class AutoEnrollService @Inject constructor(
    private val enrollmentService: BetaEnrollmentService,
    private val betaDao: BetaDao,
    private val wishlistDao: WishlistDao,
    private val enrollmentHistoryStore: EnrollmentHistoryStore,
    private val analyticsManager: AnalyticsManager,
    private val betaRepository: BetaRepository,
) {

    suspend fun enroll(packageName: String, eligible: suspend () -> Boolean = { true }): Result<Unit> =
        when (val outcome = enrollWithRetry(packageName, eligible)) {
            is EnrollmentResult.Success -> {
                // Read first: recording the join takes the app off the Watchlist, and its name with it.
                val appName = resolveAppName(packageName)
                betaRepository.recordEnrollmentStatus(packageName, outcome.status)
                enrollmentHistoryStore.record(
                    packageName = packageName,
                    appName = appName,
                    status = EnrollmentStatus.ENROLLED,
                    source = EnrollmentSource.AUTOMATIC,
                )
                // No package property: the analytics opt-in promises anonymous usage data.
                analyticsManager.capture("auto_enroll_completed")
                Result.success(Unit)
            }

            is EnrollmentResult.Error -> Result.failure(IllegalStateException(outcome.message))

            is EnrollmentResult.RateLimited -> Result.failure(IllegalStateException("Rate limited"))

            is EnrollmentResult.NoCookies ->
                Result.failure(IllegalStateException("Authentication required"))
        }

    private suspend fun enrollWithRetry(packageName: String, eligible: suspend () -> Boolean): EnrollmentResult {
        if (!eligible()) return EnrollmentResult.Error("No longer eligible")
        val initial = enrollmentService.enroll(packageName)
        if (initial !is EnrollmentResult.RateLimited) return initial
        delay(BetaEnrollmentService.RATE_LIMIT_RETRY_BACKOFF_MS)
        if (!eligible()) return EnrollmentResult.Error("No longer eligible")
        return enrollmentService.enroll(packageName)
    }

    /**
     * Wishlist entries can name apps that are not installed, so `beta_status` is checked first and
     * `wishlist` second. Falling back to the package name keeps the history screen readable rather
     * than blank when neither table knows a label yet.
     */
    private suspend fun resolveAppName(packageName: String): String = betaDao.getByPackage(packageName)?.appName
        ?: wishlistDao.getByPackage(packageName)?.appName
        ?: packageName
}
