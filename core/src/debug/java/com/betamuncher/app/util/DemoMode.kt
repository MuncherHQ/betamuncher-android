package com.betamuncher.app.util

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.BetaInfo
import com.betamuncher.app.data.repository.InstalledApp
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Developer demo mode — **debug builds only**.
 *
 * Serves a fixed, fabricated app list and beta statuses so the UI can be exercised without a real
 * Google Play session. The release source set (`core/src/release`) ships an inert stub with the
 * same API, so neither this logic nor the fabricated data exists in a release APK.
 *
 * Two invariants keep demo data from escaping the device:
 *
 * 1. **Nothing is persisted.** Demo mode is an in-memory flag; it is never written to the
 *    encrypted cookie store, so it cannot be mistaken for a real session and does not survive a
 *    process restart.
 * 2. **Nothing is uploaded.** `BetaSyncWorker` skips the crowdsource upload entirely while
 *    [isActive], so fabricated statuses can never reach `BackendSyncService`.
 */
object DemoMode {

    /**
     * Compile-time constant: `true` only in the debug source set. Guarding every demo branch with
     * `if (DemoMode.IS_SUPPORTED)` lets the compiler and R8 drop those branches from release.
     */
    const val IS_SUPPORTED: Boolean = true

    private val active = AtomicBoolean(false)

    /** Mutable per-package status, seeded from [DEFAULT_STATUSES] each time demo mode starts. */
    private val statuses = ConcurrentHashMap<String, BetaStatus>()

    val isActive: Boolean
        get() = active.get()

    /** Start demo mode with a freshly seeded status map. */
    fun activate() {
        statuses.clear()
        statuses.putAll(DEFAULT_STATUSES)
        active.set(true)
    }

    /** Stop demo mode and drop all fabricated state. Also used by tests to stay order-independent. */
    fun reset() {
        active.set(false)
        statuses.clear()
    }

    fun installedApps(): List<InstalledApp> = DEMO_APPS

    /** Record a simulated enroll/leave. Ignored unless demo mode is running. */
    fun setStatus(packageName: String, status: BetaStatus) {
        if (active.get()) statuses[packageName] = status
    }

    fun betaInfo(packageName: String): BetaInfo =
        when (statuses[packageName] ?: BetaStatus.NONE) {
            BetaStatus.OPEN -> BetaInfo(
                status = BetaStatus.OPEN,
                version = "1.2.0-beta",
                versionCode = 120,
                changelog = "• Support for offline playback improvements\n" +
                    "• Minor UI adjustments and crash fixes",
            )
            BetaStatus.ENROLLED -> BetaInfo(
                status = BetaStatus.ENROLLED,
                version = "2.5.1-beta",
                versionCode = 251,
                changelog = "• Early access to the new redesign\n" +
                    "• Fixed issue with notifications not appearing",
            )
            BetaStatus.FULL -> BetaInfo(
                status = BetaStatus.FULL,
                version = "8.9.0",
                versionCode = 890,
                changelog = "• The beta program is currently full. Try again later!",
            )
            BetaStatus.NONE -> BetaInfo(
                status = BetaStatus.NONE,
                version = "4.2.0",
                versionCode = 420,
                changelog = null,
            )
            BetaStatus.UNKNOWN -> BetaInfo(BetaStatus.UNKNOWN)
        }

    private val DEMO_APPS = listOf(
        InstalledApp("com.spotify.music", "Spotify"),
        InstalledApp("com.whatsapp", "WhatsApp"),
        InstalledApp("com.instagram.android", "Instagram"),
        InstalledApp("org.mozilla.firefox", "Firefox"),
        InstalledApp("com.Slack", "Slack"),
        InstalledApp("com.netflix.mediaclient", "Netflix"),
        InstalledApp("org.telegram.messenger", "Telegram"),
        InstalledApp("com.duolingo", "Duolingo"),
        InstalledApp("com.reddit.frontpage", "Reddit"),
    ).sortedBy { it.appName.lowercase() }

    private val DEFAULT_STATUSES = mapOf(
        "com.spotify.music" to BetaStatus.OPEN,
        "com.whatsapp" to BetaStatus.FULL,
        "com.instagram.android" to BetaStatus.ENROLLED,
        "org.mozilla.firefox" to BetaStatus.NONE,
        "com.Slack" to BetaStatus.OPEN,
        "com.netflix.mediaclient" to BetaStatus.NONE,
        "org.telegram.messenger" to BetaStatus.OPEN,
        "com.duolingo" to BetaStatus.ENROLLED,
        "com.reddit.frontpage" to BetaStatus.FULL,
        // Not installed: wishlist candidates.
        "com.snapchat.android" to BetaStatus.FULL,
        "com.pinterest" to BetaStatus.OPEN,
    )
}
