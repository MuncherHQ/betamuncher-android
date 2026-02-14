package com.betamuncher.app.data.repository

import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.BetaVersionDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.BetaChecker
import kotlinx.coroutines.flow.Flow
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
) {

    fun getAllBetaStatusFlow(): Flow<List<BetaStatusEntity>> = betaDao.getAllFlow()

    suspend fun getAllBetaStatuses(): List<BetaStatusEntity> = betaDao.getAll()

    /**
     * Full sync: scan installed apps, check beta status for each, update DB.
     * Returns [SyncResult] with counts of newly discovered open betas and slot openings.
     */
    suspend fun syncAll(
        onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> },
    ): SyncResult {
        val installed = appRepository.getInstalledUserApps()

        // Remove uninstalled apps from DB
        betaDao.removeUninstalled(installed.map { it.packageName })

        // Filter to packages that need rechecking (stale or missing cache)
        val now = System.currentTimeMillis()
        val toCheck = installed.filter { app ->
            val existing = betaDao.getByPackage(app.packageName)
            existing == null || (now - existing.checkedAt) > CACHE_MAX_AGE
        }

        if (toCheck.isEmpty()) {
            onProgress(installed.size, installed.size)
            return SyncResult(0, 0)
        }

        val results = betaChecker.checkBatchDetailed(
            packages = toCheck.map { it.packageName },
            onProgress = onProgress,
        )

        var newOpenCount = 0
        var slotOpenedCount = 0
        val entities = results.map { (pkg, betaInfo) ->
            val app = installed.first { it.packageName == pkg }
            val existing = betaDao.getByPackage(pkg)

            if (betaInfo.status == BetaStatus.OPEN && existing?.status != "OPEN") {
                newOpenCount++
                // Detect slot openings: was FULL or NONE, now OPEN
                if (existing?.status in listOf("FULL", "NONE")) {
                    slotOpenedCount++
                }
            }

            // Track version changes
            if (betaInfo.versionCode != null && betaInfo.versionCode != existing?.versionCode) {
                betaVersionDao.insert(
                    BetaVersionEntity(
                        packageName = pkg,
                        version = betaInfo.version ?: "unknown",
                        versionCode = betaInfo.versionCode,
                        detectedAt = now,
                        changelog = betaInfo.changelog,
                    ),
                )
            }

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
            )
        }

        betaDao.upsertAll(entities)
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
