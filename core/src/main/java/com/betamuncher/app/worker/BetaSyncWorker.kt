package com.betamuncher.app.worker

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.premium.PremiumFeatures
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.NotificationHelper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@HiltWorker
class BetaSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val betaRepository: BetaRepository,
    private val betaDao: BetaDao,
    private val wishlistDao: WishlistDao,
    private val notificationHelper: NotificationHelper,
    private val backendSyncService: BackendSyncService,
    private val premiumFeatures: PremiumFeatures,
    private val analyticsManager: AnalyticsManager,
    // Injected rather than reached for via the `Context.settingsDataStore` delegate, which caches
    // one instance per process: it outlives the Context it was built from, so anything using it
    // directly is a hazard under Robolectric. Same store in production (see AppModule).
    private val settingsDataStore: DataStore<Preferences>,
) : CoroutineWorker(context, params) {

    // Timestamp of the last auto-enroll call in this sync run, used to space calls past
    // BetaEnrollmentService's 5s rate-limit window so more than one enrollment succeeds.
    private var lastAutoEnrollAt = 0L

    override suspend fun doWork(): Result {
        return try {
            // Sync installed apps
            val syncResult = betaRepository.syncAll()

            // Sync wishlist items (premium only)
            val isPremium = premiumFeatures.isPremium.first()
            val autoEnrollEnabled = settingsDataStore.data
                .map { prefs -> prefs[PreferencesKeys.AUTO_ENROLL_ENABLED] ?: false }
                .first()
            if (isPremium) {
                betaRepository.syncWishlist()
            }

            // Send beta findings to the backend only if crowdsourcing is enabled AND the user has
            // completed the privacy consent flow. Gating on consent prevents any data from being
            // uploaded before the user has made a choice.
            //
            // What is uploaded is deliberately narrow: getVisibleWithBetas() returns only records
            // that actually carry a beta program (OPEN/ENROLLED/FULL) and are not hidden. Apps
            // with NONE/UNKNOWN status stay on device, so the full installed-app inventory is
            // never paired with the device id. See SECURITY.md ("QUERY_ALL_PACKAGES").
            //
            // Debug demo mode is excluded outright: its statuses are fabricated and must never
            // poison the public dataset. In release builds DemoMode.IS_SUPPORTED is a const false,
            // so this guard folds away.
            val prefs = settingsDataStore.data.first()
            val consentCompleted = prefs[PreferencesKeys.PRIVACY_CONSENT_COMPLETED] ?: false
            val crowdsourceEnabled = prefs[PreferencesKeys.CROWDSOURCE_ENABLED] ?: false
            val demoActive = DemoMode.IS_SUPPORTED && DemoMode.isActive

            if (consentCompleted && crowdsourceEnabled && !demoActive) {
                val betaReports = betaDao.getVisibleWithBetas()
                backendSyncService.sync(betaReports)
            }

            // Check if notifications are enabled in user settings
            val notificationsEnabled = settingsDataStore.data
                .map { prefs -> prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: true }
                .first()

            if (notificationsEnabled) {
                // Notify for NEW open betas
                if (syncResult.newOpenCount > 0) {
                    val unnotified = betaDao.getUnnotifiedOpenBetas()
                    if (unnotified.isNotEmpty()) {
                        notificationHelper.showNewBetasNotification(unnotified)
                        betaDao.markNotified(
                            packages = unnotified.map { it.packageName },
                            time = System.currentTimeMillis(),
                        )
                    }
                }

                // Notify for SLOT OPENINGS (FULL/NONE → OPEN transitions)
                val slotOpened = betaDao.getSlotOpenedBetas()
                if (slotOpened.isNotEmpty()) {
                    if (isPremium && autoEnrollEnabled) {
                        slotOpened.forEach { entity ->
                            autoEnrollSpaced(entity.packageName)
                        }
                    }
                    notificationHelper.showSlotOpenedNotification(slotOpened)
                    betaDao.markSlotOpenedNotified(
                        packages = slotOpened.map { it.packageName },
                        time = System.currentTimeMillis(),
                    )
                }

                // Notify for wishlist betas that became OPEN (premium only)
                if (isPremium) {
                    val wishlistOpen = wishlistDao.getUnnotifiedOpenWishlist()
                    if (wishlistOpen.isNotEmpty()) {
                        if (autoEnrollEnabled) {
                            wishlistOpen.forEach { item ->
                                autoEnrollSpaced(item.packageName)
                            }
                        }
                        notificationHelper.showWishlistOpenNotification(wishlistOpen)
                        wishlistDao.markNotified(
                            packages = wishlistOpen.map { it.packageName },
                            time = System.currentTimeMillis(),
                        )
                    }
                }
            }

            analyticsManager.capture(
                "background_sync_completed",
                mapOf(
                    "new_open_count" to syncResult.newOpenCount,
                    "slot_opened_count" to syncResult.slotOpenedCount,
                ),
            )
            analyticsManager.addBreadcrumb(
                "Background sync: ${syncResult.newOpenCount} new open",
                "worker",
            )

            Result.success()
        } catch (e: Exception) {
            analyticsManager.addBreadcrumb("Background sync failed: ${e.message}", "worker")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    /**
     * Auto-enroll a package, spacing consecutive calls past the enrollment service's rate-limit
     * window. Without this, multiple slots opening in one sync would return RateLimited for all
     * but the first and silently drop the rest. Failures are recorded as breadcrumbs rather than
     * aborting the remaining enrollments.
     */
    private suspend fun autoEnrollSpaced(packageName: String) {
        val elapsed = System.currentTimeMillis() - lastAutoEnrollAt
        if (lastAutoEnrollAt != 0L && elapsed < BetaEnrollmentService.MIN_ACTION_SPACING_MS) {
            delay(BetaEnrollmentService.MIN_ACTION_SPACING_MS - elapsed)
        }
        premiumFeatures.autoEnroll(packageName).onFailure { error ->
            analyticsManager.addBreadcrumb(
                "Auto-enroll failed for $packageName: ${error.message}",
                "worker",
            )
        }
        lastAutoEnrollAt = System.currentTimeMillis()
    }
}
