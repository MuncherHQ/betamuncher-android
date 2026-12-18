package com.betamuncher.app.worker

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.betamuncher.app.data.local.PreferenceDefaults
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.AutoEnrollService
import com.betamuncher.app.data.remote.BackendSyncService
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SyncResult
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.NotificationHelper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock

@HiltWorker
open class BetaSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val betaRepository: BetaRepository,
    private val betaDao: BetaDao,
    private val wishlistDao: WishlistDao,
    private val notificationHelper: NotificationHelper,
    private val backendSyncService: BackendSyncService,
    private val autoEnrollService: AutoEnrollService,
    private val analyticsManager: AnalyticsManager,
    // Injected rather than reached for via the `Context.settingsDataStore` delegate, which caches
    // one instance per process: it outlives the Context it was built from, so anything using it
    // directly is a hazard under Robolectric. Same store in production (see AppModule).
    private val settingsDataStore: DataStore<Preferences>,
    private val scheduler: SyncScheduler,
) : CoroutineWorker(context, params) {

    // Timestamp of the last auto-enroll call in this sync run, used to space calls past
    // BetaEnrollmentService's 5s rate-limit window so more than one enrollment succeeds.
    private var lastAutoEnrollAt = 0L

    /** True for the hourly run that checks only full betas on the Watchlist (`SyncScheduler.scheduleWatchedSync`). */
    private val watchedOnly = params.inputData.getBoolean(KEY_WATCHED_ONLY, false)

    override suspend fun doWork(): Result = try {
        val fullSyncResult = if (watchedOnly) {
            // No upload, and no re-arming of the sign-in reminder: with nothing due this run makes
            // no Play request, so finishing it does not prove the session still works.
            betaRepository.syncWatched()
            null
        } else {
            fullSync()
        }

        // The hourly and the periodic run can overlap. One at a time here, so neither enrolls nor
        // announces an opening the other is already handling.
        SyncScheduler.openingsMutex.withLock {
            handleOpenings()
            if (wishlistDao.getAll().isEmpty()) scheduler.cancelWatchedSync()
        }

        // Not reported for hourly runs, which would drown out the full syncs this event counts.
        fullSyncResult?.let { reportCompleted(it) }

        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: AuthenticationRequiredException) {
        // BetaChecker has already cleared the stored cookies, so no retry can succeed until the
        // user signs in again; retry() would only burn the attempt budget against the same wall.
        // failure() rather than success(): WorkManager schedules periodic work's next period
        // after either, while a one-off immediate sync ends FAILED instead of claiming a check
        // that never ran.
        analyticsManager.addBreadcrumb("Background sync stopped: Google sign-in required", "worker")
        remindToSignIn()
        Result.failure()
    } catch (e: Exception) {
        analyticsManager.addBreadcrumb("Background sync failed: ${e.message}", "worker")
        // The next hourly run is already the retry for a watched one.
        if (!watchedOnly && runAttemptCount < 3) Result.retry() else Result.failure()
    }

    private suspend fun fullSync(): SyncResult {
        // Sync installed apps
        val syncResult = betaRepository.syncAll()

        // Sync wishlist items
        if (!syncResult.rateLimited) betaRepository.syncWishlist()

        // Neither scan was turned away for want of a session, so any sign-in reminder from an
        // earlier lost session is stale.
        rearmSignInReminder()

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
        return syncResult
    }

    private fun reportCompleted(syncResult: SyncResult) {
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
    }

    /** Joins what auto-enroll may join, then announces whatever is still open. */
    private suspend fun handleOpenings() {
        val autoEnrollEnabled = settingsDataStore.data
            .map { prefs -> prefs[PreferencesKeys.AUTO_ENROLL_ENABLED] ?: false }
            .first()

        // Enrollment has its own opt-in; turning off notifications must not turn it off. It runs
        // before any alert is assembled, so an opening it joins is never announced as open.
        val autoEnrolled = if (autoEnrollEnabled) {
            // Notification acknowledgement cannot consume enrollment work. Failed attempts stay
            // OPEN for a later run; confirmed success persists ENROLLED and leaves these queues.
            // Joined packages keep their display name for the notification below; an installed
            // app's label wins over its wishlist entry's, as in the enrollment history.
            autoEnrollCandidates()
                .distinctBy { (packageName, _) -> packageName }
                .filter { (packageName, _) -> autoEnrollSpaced(packageName) }
                .toMap()
        } else {
            emptyMap()
        }

        // Check if notifications are enabled in user settings
        val notificationsEnabled = settingsDataStore.data
            .map { prefs -> prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: PreferenceDefaults.NOTIFICATIONS_ENABLED }
            .first()

        if (notificationsEnabled) {
            // A joined beta is announced as joined. Nothing is stamped for it: a success is never
            // attempted again, and the enrollment history keeps the record if Android drops this.
            if (autoEnrolled.isNotEmpty()) {
                notificationHelper.showAutoEnrolledNotification(autoEnrolled.values.toList())
            }

            // Every query below runs after auto-enrollment, whose verified ENROLLED status already
            // takes a joined row out of them. What it joined is also excluded by name, so "Enroll
            // now!" can never follow an enrollment however that status was persisted.
            //
            // Pending announcements survive foreground syncs and periods with notifications
            // disabled; the current run's discovery count is not a notification queue. Keep
            // them pending when Android permissions or notification settings block posting.
            val slotOpened = betaDao.getSlotOpenedBetas().filterNot { it.packageName in autoEnrolled }
            val slotPackages = slotOpened.map { it.packageName }

            // An opening never announced before sits in both queues. The slot alert speaks for it,
            // even when Android blocks that one, so a single opening never produces two alerts.
            val unnotified = betaDao.getUnnotifiedOpenBetas()
                .filterNot { it.packageName in autoEnrolled || it.packageName in slotPackages }
            if (unnotified.isNotEmpty() && notificationHelper.showNewBetasNotification(unnotified)) {
                betaDao.markNotified(
                    packages = unnotified.map { it.packageName },
                    time = System.currentTimeMillis(),
                )
            }

            if (slotOpened.isNotEmpty() && notificationHelper.showSlotOpenedNotification(slotOpened)) {
                val now = System.currentTimeMillis()
                betaDao.markSlotOpenedNotified(packages = slotPackages, time = now)
                // Otherwise the next run would announce the same beta as a new one.
                betaDao.markNotified(packages = slotPackages, time = now)
            }

            // Notify for wishlist betas that became OPEN. BetaRepository.doSyncWishlist clears
            // notifiedAt when an item leaves OPEN, so a slot that closes and re-opens is
            // announced again rather than only on its first ever opening.
            val wishlistOpen = wishlistDao.getUnnotifiedOpenWishlist().filterNot { it.packageName in autoEnrolled }
            if (wishlistOpen.isNotEmpty() && notificationHelper.showWishlistOpenNotification(wishlistOpen)) {
                wishlistDao.markNotified(
                    packages = wishlistOpen.map { it.packageName },
                    time = System.currentTimeMillis(),
                )
            }
        }
    }

    /**
     * Package to display name. The hourly run is limited to the Watchlist, so an enrollment that
     * keeps failing elsewhere is still retried only once per periodic sync.
     */
    private suspend fun autoEnrollCandidates(): List<Pair<String, String>> {
        val watched = wishlistDao.getAll().map { it.packageName }
        val installed = betaDao.getAutoEnrollCandidates().filter { !watchedOnly || it.packageName in watched }
        return installed.map { it.packageName to it.appName } +
            wishlistDao.getAutoEnrollCandidates().map { it.packageName to (it.appName ?: it.packageName) }
    }

    /**
     * Tells the user, once per lost session, that background checking has stopped. Without this
     * the session's 30-day expiry silently ends alerts and auto-enroll until the app is next opened.
     *
     * The flag is written only after Android accepted the post, so a reminder held back by the
     * in-app toggle, the runtime permission or a muted channel is retried by the next failing run
     * rather than consumed unseen: the rule the beta alert stamps already follow.
     */
    private suspend fun remindToSignIn() {
        val prefs = settingsDataStore.data.first()
        val notificationsEnabled = prefs[PreferencesKeys.NOTIFICATIONS_ENABLED] ?: PreferenceDefaults.NOTIFICATIONS_ENABLED
        val alreadyPosted = prefs[PreferencesKeys.SIGN_IN_REMINDER_POSTED] ?: false
        if (notificationsEnabled && !alreadyPosted && notificationHelper.showSignInReminder()) {
            settingsDataStore.edit { it[PreferencesKeys.SIGN_IN_REMINDER_POSTED] = true }
        }
    }

    /**
     * Re-arms the reminder for the next lost session, and withdraws one still on screen in case the
     * user signed in by opening the app rather than by tapping it.
     */
    private suspend fun rearmSignInReminder() {
        if (settingsDataStore.data.first()[PreferencesKeys.SIGN_IN_REMINDER_POSTED] == true) {
            settingsDataStore.edit { it.remove(PreferencesKeys.SIGN_IN_REMINDER_POSTED) }
            notificationHelper.cancelSignInReminder()
        }
    }

    /**
     * Auto-enroll a package, spacing consecutive calls past the enrollment service's rate-limit
     * window. Without this, multiple slots opening in one sync would return RateLimited for all
     * but the first and silently drop the rest. Failures are recorded as breadcrumbs rather than
     * aborting the remaining enrollments.
     *
     * @return whether the package was joined, so the run can leave it out of its opening alerts
     */
    private suspend fun autoEnrollSpaced(packageName: String): Boolean {
        val elapsed = System.currentTimeMillis() - lastAutoEnrollAt
        if (lastAutoEnrollAt != 0L && elapsed < BetaEnrollmentService.MIN_ACTION_SPACING_MS) {
            delay(BetaEnrollmentService.MIN_ACTION_SPACING_MS - elapsed)
        }
        val result = autoEnrollService.enroll(packageName) {
            autoEnrollCandidates().any { it.first == packageName }
        }.onFailure { error ->
            // No package name: breadcrumbs ride along with crash reports, which the opt-in promises
            // are anonymous, and which beta a user tried to join identifies an installed app.
            analyticsManager.addBreadcrumb("Auto-enroll failed: ${error.message}", "worker")
        }
        lastAutoEnrollAt = System.currentTimeMillis()
        return result.isSuccess
    }

    companion object {
        const val KEY_WATCHED_ONLY = "watched_only"
    }
}

// A rollback must never interpret an hourly request as a full sync with uploads.
@HiltWorker
class WatchedBetaSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    betaRepository: BetaRepository,
    betaDao: BetaDao,
    wishlistDao: WishlistDao,
    notificationHelper: NotificationHelper,
    backendSyncService: BackendSyncService,
    autoEnrollService: AutoEnrollService,
    analyticsManager: AnalyticsManager,
    settingsDataStore: DataStore<Preferences>,
    scheduler: SyncScheduler,
) : BetaSyncWorker(
    context,
    params,
    betaRepository,
    betaDao,
    wishlistDao,
    notificationHelper,
    backendSyncService,
    autoEnrollService,
    analyticsManager,
    settingsDataStore,
    scheduler,
)
