package com.betamuncher.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BetaDao {

    @Query("SELECT * FROM beta_status WHERE isHidden = 0 ORDER BY status ASC, appName ASC")
    fun getAllFlow(): Flow<List<BetaStatusEntity>>

    @Query("SELECT * FROM beta_status")
    suspend fun getAll(): List<BetaStatusEntity>

    @Query("SELECT * FROM beta_status WHERE isHidden = 0")
    suspend fun getAllVisible(): List<BetaStatusEntity>

    @Query("SELECT * FROM beta_status WHERE status IN ('OPEN', 'ENROLLED', 'FULL')")
    suspend fun getWithBetas(): List<BetaStatusEntity>

    @Query("SELECT * FROM beta_status WHERE status = 'OPEN' AND isHidden = 0")
    fun getOpenBetasFlow(): Flow<List<BetaStatusEntity>>

    @Query("SELECT * FROM beta_status WHERE packageName = :pkg")
    suspend fun getByPackage(pkg: String): BetaStatusEntity?

    @Upsert
    suspend fun upsertAll(entities: List<BetaStatusEntity>)

    @Query("SELECT * FROM beta_status WHERE status = 'OPEN' AND notifiedAt IS NULL")
    suspend fun getUnnotifiedOpenBetas(): List<BetaStatusEntity>

    @Query("UPDATE beta_status SET notifiedAt = :time WHERE packageName IN (:packages)")
    suspend fun markNotified(packages: List<String>, time: Long)

    @Query("DELETE FROM beta_status WHERE packageName NOT IN (:currentPackages)")
    suspend fun removeUninstalled(currentPackages: List<String>)

    // Slot-opening detection: status just changed to OPEN from FULL or NONE
    @Query(
        """
        SELECT * FROM beta_status
        WHERE status = 'OPEN'
        AND previousStatus IN ('FULL', 'NONE')
        AND slotOpenedNotifiedAt IS NULL
        """,
    )
    suspend fun getSlotOpenedBetas(): List<BetaStatusEntity>

    @Query("UPDATE beta_status SET slotOpenedNotifiedAt = :time WHERE packageName IN (:packages)")
    suspend fun markSlotOpenedNotified(packages: List<String>, time: Long)

    // Hidden apps management
    @Query("UPDATE beta_status SET isHidden = :hidden WHERE packageName = :pkg")
    suspend fun setHidden(pkg: String, hidden: Boolean)

    @Query("SELECT * FROM beta_status WHERE isHidden = 1 ORDER BY appName ASC")
    fun getHiddenFlow(): Flow<List<BetaStatusEntity>>
}
