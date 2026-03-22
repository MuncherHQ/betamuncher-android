package com.betamuncher.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BetaVersionDao {

    @Query("SELECT * FROM beta_versions WHERE packageName = :pkg ORDER BY detectedAt DESC")
    fun getVersionHistory(pkg: String): Flow<List<BetaVersionEntity>>

    @Insert
    suspend fun insert(version: BetaVersionEntity)

    @Insert
    suspend fun insertAll(versions: List<BetaVersionEntity>)

    @Query("SELECT * FROM beta_versions WHERE packageName = :pkg ORDER BY versionCode DESC LIMIT 1")
    suspend fun getLatestVersion(pkg: String): BetaVersionEntity?
}
