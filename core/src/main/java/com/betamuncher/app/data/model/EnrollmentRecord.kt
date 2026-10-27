package com.betamuncher.app.data.model

import java.time.Instant

/**
 * One in-app enroll or leave action, as shown on the enrollment history screen.
 *
 * Recorded by [com.betamuncher.app.data.remote.AutoEnrollService] for background enrollments and
 * by `HomeViewModel` for the user's own actions, and persisted by
 * [com.betamuncher.app.data.local.EnrollmentHistoryStore].
 */
data class EnrollmentRecord(
    val packageName: String,
    val appName: String,
    /** When the action was verified. Named for the first status recorded; a leave has one too. */
    val enrolledAt: Instant,
    val status: EnrollmentStatus,
    val source: EnrollmentSource,
)

/** A verified outcome. Nothing is recorded for an action Play did not confirm. */
enum class EnrollmentStatus { ENROLLED, LEFT }

/** Who started the action: the user, from Home, or auto-enroll in the background. */
enum class EnrollmentSource { MANUAL, AUTOMATIC }
