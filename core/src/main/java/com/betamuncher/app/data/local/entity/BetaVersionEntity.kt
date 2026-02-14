package com.betamuncher.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "beta_versions",
    foreignKeys = [
        ForeignKey(
            entity = BetaStatusEntity::class,
            parentColumns = ["packageName"],
            childColumns = ["packageName"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("packageName")],
)
data class BetaVersionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val packageName: String,
    val version: String,
    val versionCode: Long,
    val detectedAt: Long,
    val changelog: String? = null,
)
