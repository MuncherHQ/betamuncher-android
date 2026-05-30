package com.betamuncher.app.data.model

fun String.toBetaStatusOrUnknown(): BetaStatus =
    try {
        BetaStatus.valueOf(this)
    } catch (_: IllegalArgumentException) {
        BetaStatus.UNKNOWN
    }
