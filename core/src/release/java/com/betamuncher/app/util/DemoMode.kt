package com.betamuncher.app.util

import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.BetaInfo
import com.betamuncher.app.data.repository.InstalledApp

/**
 * Release stub for developer demo mode. Mirrors the API of the debug implementation in
 * `core/src/debug` but is completely inert: [IS_SUPPORTED] is a `const false`, so every
 * `if (DemoMode.IS_SUPPORTED)` guard folds away and R8 strips the demo branches. None of the
 * fabricated app list, statuses, or changelogs exist in a release APK.
 *
 * Do not add behavior here. If a demo feature is worth shipping, it is not a demo feature.
 */
object DemoMode {

    const val IS_SUPPORTED: Boolean = false

    val isActive: Boolean
        get() = false

    fun activate() = Unit

    fun reset() = Unit

    fun installedApps(): List<InstalledApp> = emptyList()

    fun setStatus(packageName: String, status: BetaStatus) = Unit

    fun betaInfo(packageName: String): BetaInfo = BetaInfo(BetaStatus.UNKNOWN)
}
