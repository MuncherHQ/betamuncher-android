package com.betamuncher.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.betamuncher.app.data.local.entity.WishlistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WishlistDao {

    @Query("SELECT * FROM wishlist ORDER BY addedAt DESC")
    fun getAllFlow(): Flow<List<WishlistEntity>>

    @Query("SELECT * FROM wishlist")
    suspend fun getAll(): List<WishlistEntity>

    @Query("SELECT * FROM wishlist WHERE packageName = :pkg")
    suspend fun getByPackage(pkg: String): WishlistEntity?

    @Upsert
    suspend fun upsert(entity: WishlistEntity)

    @Query("DELETE FROM wishlist WHERE packageName = :pkg")
    suspend fun remove(pkg: String)

    @Query("SELECT * FROM wishlist WHERE currentStatus = 'OPEN' AND notifiedAt IS NULL")
    suspend fun getUnnotifiedOpenWishlist(): List<WishlistEntity>

    @Query("SELECT * FROM wishlist WHERE currentStatus = 'OPEN'")
    suspend fun getAutoEnrollCandidates(): List<WishlistEntity>

    // Preserve the reset performed by a concurrent status update or successful auto-enrollment.
    @Query("UPDATE wishlist SET notifiedAt = :time WHERE packageName IN (:packages) AND currentStatus = 'OPEN'")
    suspend fun markNotified(packages: List<String>, time: Long)
}
