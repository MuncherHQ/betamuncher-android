package com.betamuncher.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.betamuncher.app.data.local.entity.WishlistEntity
import kotlinx.coroutines.flow.Flow

/**
 * The Watchlist: betas the user is waiting for, installed or not (the table predates the name).
 *
 * An installed app's status lives in `beta_status`, which the installed-app scan keeps current, so
 * this table's own status columns only count for a package with no visible row there. The queries
 * below resolve that, which is what keeps an installed app from being announced twice.
 */
@Dao
interface WishlistDao {

    @Query(
        """
        SELECT w.packageName, COALESCE(b.appName, w.appName) AS appName, w.addedAt,
            COALESCE(b.checkedAt, w.lastCheckedAt) AS lastCheckedAt,
            COALESCE(b.status, w.currentStatus) AS currentStatus, w.notifiedAt
        FROM wishlist w
        LEFT JOIN beta_status b ON b.packageName = w.packageName AND b.isHidden = 0
        ORDER BY w.addedAt DESC
        """,
    )
    fun getAllFlow(): Flow<List<WishlistEntity>>

    @Query("SELECT packageName FROM wishlist")
    fun getPackageNamesFlow(): Flow<List<String>>

    /** Raw rows: an installed app's status here may be stale or missing. */
    @Query("SELECT * FROM wishlist")
    suspend fun getAll(): List<WishlistEntity>

    @Query("SELECT * FROM wishlist WHERE packageName = :pkg")
    suspend fun getByPackage(pkg: String): WishlistEntity?

    @Upsert
    suspend fun upsert(entity: WishlistEntity)

    @Query("DELETE FROM wishlist WHERE packageName = :pkg")
    suspend fun remove(pkg: String)

    @Query(
        """
        SELECT * FROM wishlist WHERE currentStatus = 'OPEN' AND notifiedAt IS NULL
        AND packageName NOT IN (SELECT packageName FROM beta_status WHERE isHidden = 0)
        """,
    )
    suspend fun getUnnotifiedOpenWishlist(): List<WishlistEntity>

    @Query(
        """
        SELECT * FROM wishlist WHERE currentStatus = 'OPEN'
        AND packageName NOT IN (SELECT packageName FROM beta_status WHERE isHidden = 0)
        """,
    )
    suspend fun getAutoEnrollCandidates(): List<WishlistEntity>

    // Preserve the reset performed by a concurrent status update or successful auto-enrollment.
    @Query("UPDATE wishlist SET notifiedAt = :time WHERE packageName IN (:packages) AND currentStatus = 'OPEN'")
    suspend fun markNotified(packages: List<String>, time: Long)
}
