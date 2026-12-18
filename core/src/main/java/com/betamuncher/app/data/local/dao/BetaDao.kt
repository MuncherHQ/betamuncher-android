package com.betamuncher.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import kotlinx.coroutines.flow.Flow

/** Well under the 999 bound variables SQLite allows per statement on API 26–30. */
private const val MAX_PACKAGES_PER_DELETE = 500

@Dao
interface BetaDao {

    @Query("SELECT * FROM beta_status WHERE isHidden = 0 ORDER BY status ASC, appName ASC")
    fun getAllFlow(): Flow<List<BetaStatusEntity>>

    @Query("SELECT * FROM beta_status")
    suspend fun getAll(): List<BetaStatusEntity>

    /**
     * Every non-hidden record — including apps with **no** beta program (`NONE`/`UNKNOWN`), i.e.
     * effectively the installed-app inventory.
     *
     * NEVER use this for crowdsource upload. Uploading it would ship the user's full app list to
     * the backend paired with a stable device id, contradicting SECURITY.md and the Play Data
     * Safety declaration. Use [getVisibleWithBetas] instead.
     */
    @Query("SELECT * FROM beta_status WHERE isHidden = 0")
    suspend fun getAllVisible(): List<BetaStatusEntity>

    /**
     * Records that actually carry a beta program and are not hidden by the user. This is the only
     * query permitted to feed `BackendSyncService`: apps with `NONE`/`UNKNOWN` status carry no
     * beta signal, so they are withheld rather than uploaded.
     */
    @Query("SELECT * FROM beta_status WHERE status IN ('OPEN', 'ENROLLED', 'FULL') AND isHidden = 0")
    suspend fun getVisibleWithBetas(): List<BetaStatusEntity>

    @Query("SELECT * FROM beta_status WHERE packageName = :pkg")
    suspend fun getByPackage(pkg: String): BetaStatusEntity?

    @Upsert
    suspend fun upsertAll(entities: List<BetaStatusEntity>)

    @Query("SELECT * FROM beta_status WHERE status = 'OPEN' AND notifiedAt IS NULL AND isHidden = 0")
    suspend fun getUnnotifiedOpenBetas(): List<BetaStatusEntity>

    @Query("UPDATE beta_status SET notifiedAt = :time WHERE packageName IN (:packages) AND status = 'OPEN' AND isHidden = 0")
    suspend fun markNotified(packages: List<String>, time: Long)

    @Query("SELECT packageName FROM beta_status")
    suspend fun getAllPackageNames(): List<String>

    /** Binds one variable per package: callers must keep [packages] under SQLite's variable limit. */
    @Query("DELETE FROM beta_status WHERE packageName IN (:packages)")
    suspend fun deleteByPackages(packages: List<String>)

    /**
     * Delete every row whose package is not in [currentPackages]; this is how an uninstalled app,
     * and by cascade its version history, leaves the database.
     *
     * The difference is taken in Kotlin rather than as `NOT IN (:currentPackages)`. SQLite binds
     * one variable per list element and API 26–30 ship it with a 999-variable limit, so a device
     * with more than 999 apps crashed every scan. Deletes go out in chunks well under the limit,
     * inside one transaction so no reader sees half of them.
     *
     * An empty [currentPackages] deletes nothing: it means PackageManager returned nothing, not
     * that every app was uninstalled.
     */
    @Transaction
    suspend fun removeUninstalled(currentPackages: List<String>) {
        if (currentPackages.isEmpty()) return
        val installed = currentPackages.toHashSet()
        getAllPackageNames()
            .filterNot { it in installed }
            .chunked(MAX_PACKAGES_PER_DELETE)
            .forEach { deleteByPackages(it) }
    }

    // Slot-opening detection: status just changed to OPEN from FULL or NONE
    @Query(
        """
        SELECT * FROM beta_status
        WHERE status = 'OPEN'
        AND previousStatus IN ('FULL', 'NONE')
        AND slotOpenedNotifiedAt IS NULL
        AND isHidden = 0
        """,
    )
    suspend fun getSlotOpenedBetas(): List<BetaStatusEntity>

    // Alert delivery and enrollment are independent: an announced slot still needs enrollment
    // after a failed attempt, or when the user enables auto-enrollment after seeing the alert.
    // Being on the Watchlist asks for the beta outright, however it came to be open.
    @Query(
        """
        SELECT * FROM beta_status
        WHERE status = 'OPEN'
        AND (previousStatus IN ('FULL', 'NONE') OR packageName IN (SELECT packageName FROM wishlist))
        AND isHidden = 0
        """,
    )
    suspend fun getAutoEnrollCandidates(): List<BetaStatusEntity>

    // Auto-enrollment may have already changed the captured OPEN row to ENROLLED. Do not restore
    // an opening's stamp after that status change cleared it for the next opening.
    @Query("UPDATE beta_status SET slotOpenedNotifiedAt = :time WHERE packageName IN (:packages) AND status = 'OPEN' AND isHidden = 0")
    suspend fun markSlotOpenedNotified(packages: List<String>, time: Long)

    // Hidden apps management
    @Query("UPDATE beta_status SET isHidden = :hidden WHERE packageName = :pkg")
    suspend fun setHidden(pkg: String, hidden: Boolean)

    @Query("SELECT * FROM beta_status WHERE isHidden = 1 ORDER BY appName ASC")
    fun getHiddenFlow(): Flow<List<BetaStatusEntity>>
}
