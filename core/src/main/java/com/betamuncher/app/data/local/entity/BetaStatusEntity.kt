package com.betamuncher.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "beta_status")
data class BetaStatusEntity(
    @PrimaryKey
    val packageName: String,
    val appName: String,
    val status: String,
    val checkedAt: Long,
    val notifiedAt: Long? = null,
    val previousStatus: String? = null,
    val slotOpenedNotifiedAt: Long? = null,
    val isHidden: Boolean = false,
    val currentVersion: String? = null,
    val versionCode: Long? = null,
)
