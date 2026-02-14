package com.betamuncher.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "wishlist")
data class WishlistEntity(
    @PrimaryKey
    val packageName: String,
    val appName: String? = null,
    val addedAt: Long,
    val lastCheckedAt: Long? = null,
    val currentStatus: String? = null,
    val notifiedAt: Long? = null,
)
