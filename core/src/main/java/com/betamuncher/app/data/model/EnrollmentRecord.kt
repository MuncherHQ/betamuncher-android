package com.betamuncher.app.data.model

import java.time.Instant

/**
 * One in-app enrollment action, as shown on the enrollment history screen.
 *
 * Recorded by [com.betamuncher.app.data.remote.AutoEnrollService] and persisted by
 * [com.betamuncher.app.data.local.EnrollmentHistoryStore].
 */
data class EnrollmentRecord(
    val packageName: String,
    val appName: String,
    val enrolledAt: Instant,
    val status: EnrollmentStatus,
)

/** A verified outcome. Nothing is recorded for an action Play did not confirm. */
enum class EnrollmentStatus { ENROLLED, LEFT }
