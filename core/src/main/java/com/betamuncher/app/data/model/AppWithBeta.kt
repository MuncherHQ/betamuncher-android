package com.betamuncher.app.data.model

data class AppWithBeta(
    val packageName: String,
    val appName: String,
    val status: BetaStatus,
    val checkedAt: Long,
    val currentVersion: String? = null,
    val isWatched: Boolean = false,
)
