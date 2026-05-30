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
    private val betaChecker: BetaChecker,
    private val appRepository: AppRepository,
    private val db: AppDatabase,
) {

    private val syncMutex = Mutex()

    fun getAllBetaStatusFlow(): Flow<List<BetaStatusEntity>> = betaDao.getAllFlow()

    suspend fun getAllBetaStatuses(): List<BetaStatusEntity> = betaDao.getAll()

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
     */
    suspend fun syncWishlist(
        wishlistDao: WishlistDao,
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val wishlistItems = wishlistDao.getAll()
        if (wishlistItems.isEmpty()) return 0

        val results = betaChecker.checkBatch(
            packages = wishlistItems.map { it.packageName },
            onProgress = onProgress,
        )

        val now = System.currentTimeMillis()
        var newOpenCount = 0

        results.forEach { (pkg, status) ->
            val existing = wishlistItems.first { it.packageName == pkg }

            if (status == BetaStatus.OPEN && existing.currentStatus != "OPEN") {
                newOpenCount++
            }

            wishlistDao.upsert(
                existing.copy(
                    currentStatus = status.name,
                    lastCheckedAt = now,
                    appName = existing.appName ?: pkg,
                ),
            )
        }

        return newOpenCount
    }

    companion object {
        private const val CACHE_MAX_AGE = 6 * 60 * 60 * 1000L // 6 hours
    }
}
