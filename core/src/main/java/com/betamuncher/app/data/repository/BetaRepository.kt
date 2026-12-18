package com.betamuncher.app.data.repository

import androidx.room.withTransaction
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.BetaChecker
import com.betamuncher.app.data.remote.BetaInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

data class SyncResult(val newOpenCount: Int, val slotOpenedCount: Int, val rateLimited: Boolean = false)

@Singleton
class BetaRepository @Inject constructor(
    private val betaDao: BetaDao,
    private val betaVersionDao: BetaVersionDao,
    private val wishlistDao: WishlistDao,
    private val betaChecker: BetaChecker,
    private val appRepository: AppRepository,
    private val db: AppDatabase,
) {

    private val syncMutex = Mutex()

    fun getAllBetaStatusFlow(): Flow<List<BetaStatusEntity>> = betaDao.getAllFlow()

    suspend fun getAllBetaStatuses(): List<BetaStatusEntity> = betaDao.getAllVisible()

    suspend fun setHidden(packageName: String, hidden: Boolean) = betaDao.setHidden(packageName, hidden)

    /** Packages on the Watchlist, installed or not. */
    fun getWatchedPackagesFlow(): Flow<Set<String>> = wishlistDao.getPackageNamesFlow().map { it.toSet() }

    /** Put an installed app on the Watchlist, or take it off. Joining the beta also takes it off. */
    suspend fun setWatched(packageName: String, watched: Boolean) {
        if (!watched) return wishlistDao.remove(packageName)
        db.withTransaction<Unit> {
            if (wishlistDao.getByPackage(packageName) == null) {
                wishlistDao.upsert(
                    WishlistEntity(
                        packageName = packageName,
                        // Kept for when the app is uninstalled and beta_status no longer names it.
                        appName = betaDao.getByPackage(packageName)?.appName,
                        addedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /**
     * Persist the canonical Play status verified by a successful enroll/leave action.
     * Advance each cache timestamp even within the same millisecond. Scans compare their
     * original timestamp with the transaction's fresh row before merging, so an older Play
     * response cannot restore the pre-enrollment status and this write need not wait for a scan.
     *
     * A verified action also counts as the user having seen the beta, so its "new open beta" stamp
     * is set if it was still empty. Without that, a beta joined before its alert went out (auto-enroll
     * now runs first, and a user can enroll from Home before the worker's next run) had no stamp,
     * and leaving it later made the worker announce "X has an open beta!" about the very program the
     * user had just walked out of.
     *
     * Joining or leaving also settles the Watchlist entry. Joining is what it was waiting for, and a
     * beta the user just left must not be joined again by auto-enroll because it was still listed.
     * Any other change, which only [recheck] reports, keeps the entry waiting.
     */
    suspend fun recordEnrollmentStatus(packageName: String, status: BetaStatus) {
        persistStatus(packageName, status, verifiedAction = true)
    }

    private suspend fun persistStatus(packageName: String, status: BetaStatus, verifiedAction: Boolean) {
        db.withTransaction<Unit> {
            val now = System.currentTimeMillis()
            val installed = betaDao.getByPackage(packageName)
            val wished = wishlistDao.getByPackage(packageName)
            installed?.let { existing ->
                betaDao.upsertAll(
                    listOf(
                        existing.copy(
                            status = status.name,
                            checkedAt = maxOf(now, existing.checkedAt + 1),
                            notifiedAt = existing.notifiedAt ?: now,
                            previousStatus = existing.status,
                            slotOpenedNotifiedAt = slotNotificationAfterStatus(status, existing),
                        ),
                    ),
                )
            }
            val before = installed?.takeUnless { it.isHidden }?.status ?: wished?.currentStatus
            if (verifiedAction || joined(status.name, before) || before == BetaStatus.ENROLLED.name) {
                wishlistDao.remove(packageName)
            } else if (wished != null) {
                wishlistDao.upsert(
                    wished.copy(
                        currentStatus = status.name,
                        lastCheckedAt = maxOf(now, (wished.lastCheckedAt ?: 0L) + 1),
                        notifiedAt = if (status == BetaStatus.OPEN) wished.notifiedAt ?: now else null,
                    ),
                )
            }
        }
    }

    /**
     * Checks [packageName] on Play now, ignoring the cache, and returns its status if that changed.
     *
     * Does not take [syncMutex]: a full scan can hold it for minutes, and [recordEnrollmentStatus]
     * is already safe beside one. An unchanged status is not written, because that would replace the
     * `previousStatus` that still marks an open slot as newly opened for auto-enroll. Neither is
     * UNKNOWN, which must never overwrite a known status (ADR-0006).
     */
    suspend fun recheck(packageName: String): BetaStatus? {
        val status = betaChecker.checkBeta(packageName)
        if (status == BetaStatus.UNKNOWN) return null
        val installed = betaDao.getByPackage(packageName)
        // An installed app's status lives in beta_status alone; its Watchlist entry carries none, and
        // reading that as a change would overwrite previousStatus.
        val wished = wishlistDao.getByPackage(packageName)?.takeIf { installed == null || installed.isHidden }
        val changed = (installed != null && installed.status != status.name) ||
            (wished != null && wished.currentStatus != status.name)
        if (!changed) return null
        persistStatus(packageName, status, verifiedAction = false)
        return status
    }

    /**
     * Full sync: scan installed apps, check beta status for each, update DB.
     * Returns [SyncResult] with counts of newly discovered open betas and slot openings.
     * Waits for an active scan, then re-evaluates the current cache before checking packages.
     */
    suspend fun syncAll(onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> }): SyncResult = syncMutex.withLock {
        doSyncAll(onProgress)
    }

    /**
     * The scan between full syncs: only Watchlist betas still waiting for a slot, installed or not,
     * under the shorter [WATCHED_CACHE_MAX_AGE]. Same persistence paths as [syncAll] and
     * [syncWishlist], so an opening found here drives the same alerts and auto-enrollment.
     */
    suspend fun syncWatched() = syncMutex.withLock<Unit> {
        if (doSyncAll(onProgress = { _, _ -> }, watchedOnly = true).rateLimited) return@withLock
        doSyncWishlist(onProgress = { _, _ -> }, watchedOnly = true)
    }

    private suspend fun doSyncAll(onProgress: (checked: Int, total: Int) -> Unit, watchedOnly: Boolean = false): SyncResult {
        val installed = appRepository.getInstalledUserApps()
        val installedPackages = installed.map { it.packageName }

        // Guard: skip removeUninstalled if list is empty to avoid deleting everything
        if (installedPackages.isNotEmpty()) {
            betaDao.removeUninstalled(installedPackages)
        }

        // Pre-fetch all existing statuses into a map (eliminates N+1 queries)
        val existingMap = betaDao.getAll().associateBy { it.packageName }
        val watched = wishlistDao.getAll().mapTo(mutableSetOf()) { it.packageName }

        // Filter to packages that need rechecking (stale or missing cache, and not hidden)
        val now = System.currentTimeMillis()
        val toCheck = installed.filter { app ->
            val existing = existingMap[app.packageName]
            val awaitingSlot = app.packageName in watched && (existing == null || isAwaitingSlot(existing.status))
            (awaitingSlot || !watchedOnly) && needsStatusCheck(existing, now, awaitingSlot)
        }

        if (toCheck.isEmpty()) {
            onProgress(installed.size, installed.size)
            return SyncResult(0, 0)
        }

        // Persist chunk by chunk rather than once at the end. At 1–2 s per paced request a few
        // hundred apps outlast WorkManager's 10-minute limit; with a single final write the worker
        // was stopped with nothing saved, and every later run started over and died the same way.
        // Now a stopped scan keeps every finished chunk, and their fresh checkedAt lets the next
        // run pick up where this one ended.
        val appNames = installed.associate { it.packageName to it.appName }
        var newOpenCount = 0
        var slotOpenedCount = 0
        val rateLimited = betaChecker.checkBatchDetailed(
            packages = toCheck.map { it.packageName },
            chunkSize = SCAN_CHUNK_SIZE,
            onProgress = onProgress,
        ) { chunk ->
            val found = persistInstalledResults(chunk, appNames, existingMap, checkedAt = System.currentTimeMillis())
            newOpenCount += found.newOpenCount
            slotOpenedCount += found.slotOpenedCount
        }
        return SyncResult(newOpenCount, slotOpenedCount, rateLimited)
    }

    /**
     * Merge Play [results] into `beta_status` in one transaction over freshly read rows
     * (ADR-0007), and count the openings they reveal. A scan calls this once per chunk, stamping
     * [checkedAt] with the time that chunk finished rather than the time the scan began.
     *
     * [snapshot] is the pre-scan read the packages were chosen from. A row whose `checkedAt` has
     * moved since was written by a verified enrollment while the request was in flight, and the
     * older Play answer must not overwrite it.
     */
    private suspend fun persistInstalledResults(
        results: Map<String, BetaInfo>,
        appNames: Map<String, String>,
        snapshot: Map<String, BetaStatusEntity>,
        checkedAt: Long,
    ): SyncResult {
        var newOpenCount = 0
        var slotOpenedCount = 0

        db.withTransaction {
            // Re-fetch inside transaction for fresh notifiedAt/previousStatus/slotOpenedNotifiedAt
            val freshMap = betaDao.getAll().associateBy { it.packageName }
            val entities = mutableListOf<BetaStatusEntity>()
            val versionInserts = mutableListOf<BetaVersionEntity>()

            for ((pkg, betaInfo) in results) {
                val appName = appNames[pkg] ?: continue
                val existing = freshMap[pkg]
                // A verified enrollment may have updated this package during the network phase.
                if (existing?.checkedAt != snapshot[pkg]?.checkedAt) continue

                if (betaInfo.status == BetaStatus.OPEN && existing?.status != "OPEN") {
                    newOpenCount++
                    if (existing?.status in listOf("FULL", "NONE")) {
                        slotOpenedCount++
                    }
                }

                if (betaInfo.versionCode != null && betaInfo.versionCode != existing?.versionCode) {
                    versionInserts.add(
                        BetaVersionEntity(
                            packageName = pkg,
                            version = betaInfo.version ?: "unknown",
                            versionCode = betaInfo.versionCode,
                            detectedAt = checkedAt,
                            changelog = betaInfo.changelog,
                        ),
                    )
                }

                entities.add(
                    BetaStatusEntity(
                        packageName = pkg,
                        appName = appName,
                        status = betaInfo.status.name,
                        checkedAt = checkedAt,
                        notifiedAt = existing?.notifiedAt,
                        previousStatus = previousStatusAfterSync(betaInfo.status, existing),
                        slotOpenedNotifiedAt = slotNotificationAfterStatus(betaInfo.status, existing),
                        isHidden = existing?.isHidden ?: false,
                        currentVersion = betaInfo.version ?: existing?.currentVersion,
                        versionCode = betaInfo.versionCode ?: existing?.versionCode,
                    ),
                )
            }

            betaDao.upsertAll(entities)
            entities.filter { joined(it.status, freshMap[it.packageName]?.status) }
                .forEach { wishlistDao.remove(it.packageName) }
            if (versionInserts.isNotEmpty()) {
                betaVersionDao.insertAll(versionInserts)
            }
        }

        return SyncResult(newOpenCount, slotOpenedCount)
    }

    /**
     * Sync Watchlist items that the installed-app scan does not cover: apps that are not installed,
     * and hidden ones. An installed app is checked once, by [syncAll].
     * Returns count of newly discovered open betas in wishlist.
     *
     * Mirrors [syncAll]'s protections: waits for [syncMutex], skips recently checked packages
     * ([CACHE_MAX_AGE], or [WATCHED_CACHE_MAX_AGE] while full), and writes results in a single
     * transaction. Waiting preserves immediate checks for newly added wishlist items even when a
     * foreground scan is already running.
     */
    suspend fun syncWishlist(onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> }): Int = syncMutex.withLock {
        doSyncWishlist(onProgress)
    }

    private suspend fun doSyncWishlist(onProgress: (checked: Int, total: Int) -> Unit, watchedOnly: Boolean = false): Int {
        val scannedAsInstalled = betaDao.getAllVisible().mapTo(mutableSetOf()) { it.packageName }
        val wishlistItems = wishlistDao.getAll().filterNot { it.packageName in scannedAsInstalled }
        if (wishlistItems.isEmpty()) return 0
        val existingMap = wishlistItems.associateBy { it.packageName }

        val now = System.currentTimeMillis()
        val toCheck = wishlistItems.filter { needsStatusCheck(it, now, watchedOnly) }
        if (toCheck.isEmpty()) {
            onProgress(wishlistItems.size, wishlistItems.size)
            return 0
        }

        val results = betaChecker.checkBatch(
            packages = toCheck.map { it.packageName },
            onProgress = onProgress,
        )

        var newOpenCount = 0
        db.withTransaction {
            // An item may have been removed or renamed while Play requests were in flight.
            val freshMap = wishlistDao.getAll().associateBy { it.packageName }
            for ((pkg, status) in results) {
                val existing = freshMap[pkg] ?: continue
                if (existing.lastCheckedAt != existingMap[pkg]?.lastCheckedAt) continue

                if (status == BetaStatus.OPEN && existing.currentStatus != "OPEN") {
                    newOpenCount++
                }
                if (joined(status.name, existing.currentStatus)) {
                    wishlistDao.remove(pkg)
                    continue
                }

                wishlistDao.upsert(
                    existing.copy(
                        currentStatus = status.name,
                        lastCheckedAt = now,
                        appName = existing.appName ?: pkg,
                        // Clearing notifiedAt on the way out of OPEN is what makes a *re*-opened
                        // slot notifiable again. getUnnotifiedOpenWishlist() matches on
                        // `notifiedAt IS NULL`, so carrying the stamp forward unconditionally
                        // meant an OPEN -> FULL -> OPEN wishlist item was announced once and then
                        // silently never again. Installed apps reset their slot notification
                        // stamp on the same transition.
                        notifiedAt = if (status == BetaStatus.OPEN) existing.notifiedAt else null,
                    ),
                )
            }
        }

        return newOpenCount
    }

    companion object {
        private const val CACHE_MAX_AGE = 6 * 60 * 60 * 1000L // 6 hours

        /**
         * For Watchlist betas waiting for a slot. Half of `SyncScheduler`'s hourly watched period,
         * because WorkManager may run two periods closer together than an hour.
         */
        private const val WATCHED_CACHE_MAX_AGE = 30 * 60 * 1000L // 30 minutes

        /**
         * Packages per write during a full scan: roughly half a minute of paced requests, so a
         * stopped scan loses at most that much work while a large device still writes only a
         * couple of dozen short transactions.
         */
        private const val SCAN_CHUNK_SIZE = 25

        /**
         * A hidden app is not scanned at all: the user has said its status does not matter, and
         * each check is a paced Play request. Its row keeps the checkedAt of its last check, so
         * it is stale, and rechecked by the next scan, as soon as it is unhidden.
         */
        private fun needsStatusCheck(existing: BetaStatusEntity?, now: Long, awaitingSlot: Boolean): Boolean = when {
            existing == null -> true
            existing.isHidden -> false
            else -> existing.status == BetaStatus.UNKNOWN.name || (now - existing.checkedAt) > cacheMaxAge(awaitingSlot)
        }

        private fun needsStatusCheck(item: WishlistEntity, now: Long, watchedOnly: Boolean): Boolean {
            val awaitingSlot = item.currentStatus == null || isAwaitingSlot(item.currentStatus)
            return when {
                watchedOnly && !awaitingSlot -> false
                item.currentStatus == null || item.currentStatus == BetaStatus.UNKNOWN.name -> true
                else -> item.lastCheckedAt == null || (now - item.lastCheckedAt) > cacheMaxAge(awaitingSlot)
            }
        }

        private fun cacheMaxAge(awaitingSlot: Boolean): Long = if (awaitingSlot) WATCHED_CACHE_MAX_AGE else CACHE_MAX_AGE

        /** UNKNOWN counts: one unreadable page must not silently drop a beta out of the hourly checks. */
        private fun isAwaitingSlot(status: String?): Boolean = status == BetaStatus.FULL.name || status == BetaStatus.UNKNOWN.name

        /**
         * The user joined since the last check, so the Watchlist entry is done. A first check that
         * finds them already enrolled is not a join: the entry stays, showing that status, rather
         * than vanishing right after it was added.
         */
        private fun joined(status: String, before: String?): Boolean =
            status == BetaStatus.ENROLLED.name && before != null && before != BetaStatus.ENROLLED.name

        private fun slotNotificationAfterStatus(status: BetaStatus, existing: BetaStatusEntity?): Long? =
            if (status == BetaStatus.OPEN) existing?.slotOpenedNotifiedAt else null

        private fun previousStatusAfterSync(status: BetaStatus, existing: BetaStatusEntity?): String? =
            if (status == BetaStatus.OPEN && existing?.status == "OPEN") {
                // Keep the opening while its slot remains available. Notification acknowledgement
                // must not consume auto-enrollment eligibility after a failed attempt or later opt-in.
                existing.previousStatus?.takeIf { it in listOf("FULL", "NONE") } ?: existing.status
            } else {
                existing?.status
            }
    }
}
