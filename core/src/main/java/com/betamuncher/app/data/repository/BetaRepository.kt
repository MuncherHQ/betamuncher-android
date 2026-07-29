package com.betamuncher.app.data.repository

import androidx.room.withTransaction
import com.betamuncher.app.data.local.AppDatabase
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.BetaChecker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject

data class SyncResult(
    val newOpenCount: Int,
    val slotOpenedCount: Int,
)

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

    suspend fun getAllBetaStatuses(): List<BetaStatusEntity> = betaDao.getAll()

    suspend fun setHidden(packageName: String, hidden: Boolean) =
        betaDao.setHidden(packageName, hidden)

    /**
     * Full sync: scan installed apps, check beta status for each, update DB.
     * Returns [SyncResult] with counts of newly discovered open betas and slot openings.
     */
    suspend fun syncAll(
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): SyncResult {
        // Skip if a sync is already in flight (e.g. Worker + ViewModel racing)
        if (!syncMutex.tryLock()) return SyncResult(0, 0)
        return try {
            doSyncAll(onProgress)
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun doSyncAll(
        onProgress: (checked: Int, total: Int) -> Unit,
    ): SyncResult {
        val installed = appRepository.getInstalledUserApps()
        val installedPackages = installed.map { it.packageName }

        // Guard: skip removeUninstalled if list is empty to avoid deleting everything
        if (installedPackages.isNotEmpty()) {
            betaDao.removeUninstalled(installedPackages)
        }

        // Pre-fetch all existing statuses into a map (eliminates N+1 queries)
        val existingMap = betaDao.getAll().associateBy { it.packageName }

        // Filter to packages that need rechecking (stale or missing cache)
        val now = System.currentTimeMillis()
        val toCheck = installed.filter { app ->
            val existing = existingMap[app.packageName]
            existing == null ||
                existing.status == BetaStatus.UNKNOWN.name ||
                (now - existing.checkedAt) > CACHE_MAX_AGE
        }

        if (toCheck.isEmpty()) {
            onProgress(installed.size, installed.size)
            return SyncResult(0, 0)
        }

        val results = betaChecker.checkBatchDetailed(
            packages = toCheck.map { it.packageName },
            onProgress = onProgress,
        )

        // Execute in a single transaction with fresh data to prevent stale overwrites
        var newOpenCount = 0
        var slotOpenedCount = 0

        db.withTransaction {
            // Re-fetch inside transaction for fresh notifiedAt/previousStatus/slotOpenedNotifiedAt
            val freshMap = betaDao.getAll().associateBy { it.packageName }
            val entities = mutableListOf<BetaStatusEntity>()
            val versionInserts = mutableListOf<BetaVersionEntity>()

            for ((pkg, betaInfo) in results) {
                val app = installed.firstOrNull { it.packageName == pkg } ?: continue
                val existing = freshMap[pkg]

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
                            detectedAt = now,
                            changelog = betaInfo.changelog,
                        ),
                    )
                }

                entities.add(
                    BetaStatusEntity(
                        packageName = pkg,
                        appName = app.appName,
                        status = betaInfo.status.name,
                        checkedAt = now,
                        notifiedAt = existing?.notifiedAt,
                        previousStatus = existing?.status,
                        slotOpenedNotifiedAt = existing?.slotOpenedNotifiedAt,
                        isHidden = existing?.isHidden ?: false,
                        currentVersion = betaInfo.version ?: existing?.currentVersion,
                        versionCode = betaInfo.versionCode ?: existing?.versionCode,
                    ),
                )
            }

            betaDao.upsertAll(entities)
            if (versionInserts.isNotEmpty()) {
                betaVersionDao.insertAll(versionInserts)
            }
        }

        return SyncResult(newOpenCount, slotOpenedCount)
    }

    /**
     * Sync wishlist items: check beta status for each wishlisted package.
     * Returns count of newly discovered open betas in wishlist.
     *
     * Mirrors [syncAll]'s protections: guarded by [syncMutex] (dropped if a sync is already
     * in flight), skips packages checked within [CACHE_MAX_AGE], and writes results in a
     * single transaction.
     */
    suspend fun syncWishlist(
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        if (!syncMutex.tryLock()) return 0
        return try {
            doSyncWishlist(onProgress)
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun doSyncWishlist(
        onProgress: (checked: Int, total: Int) -> Unit,
    ): Int {
        val wishlistItems = wishlistDao.getAll()
        if (wishlistItems.isEmpty()) return 0

        val now = System.currentTimeMillis()
        val toCheck = wishlistItems.filter { item ->
            item.currentStatus == null ||
                item.currentStatus == BetaStatus.UNKNOWN.name ||
                item.lastCheckedAt == null ||
                (now - item.lastCheckedAt) > CACHE_MAX_AGE
        }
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
            for ((pkg, status) in results) {
                val existing = wishlistItems.firstOrNull { it.packageName == pkg } ?: continue

                if (status == BetaStatus.OPEN && existing.currentStatus != "OPEN") {
                    newOpenCount++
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
                        // silently never again. beta_status gets this via its previousStatus
                        // transition check (BetaDao.getSlotOpenedBetas); the wishlist table has no
                        // previousStatus column, so the stamp itself carries the state.
                        notifiedAt = if (status == BetaStatus.OPEN) existing.notifiedAt else null,
                    ),
                )
            }
        }

        return newOpenCount
    }

    companion object {
        private const val CACHE_MAX_AGE = 6 * 60 * 60 * 1000L // 6 hours
    }
}
