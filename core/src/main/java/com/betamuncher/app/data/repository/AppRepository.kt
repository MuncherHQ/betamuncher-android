package com.betamuncher.app.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import com.betamuncher.app.util.DemoMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class InstalledApp(
    val packageName: String,
    val appName: String,
)

class AppRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    suspend fun getInstalledUserApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        // Debug-only demo mode. Folds away in release builds (IS_SUPPORTED is a const false).
        if (DemoMode.IS_SUPPORTED && DemoMode.isActive) {
            return@withContext DemoMode.installedApps()
        }

        val pm = context.packageManager
        // Flags 0: only packageName/flags/label are read below, so never request the metadata
        // Bundle — it is unused and inflating it for every installed app is pure overhead.
        val packages = pm.getInstalledApplications(0)

        packages
            .filter { appInfo -> isScannable(appInfo) && appInfo.packageName != context.packageName }
            .map { appInfo ->
                InstalledApp(
                    packageName = appInfo.packageName,
                    appName = pm.getApplicationLabel(appInfo).toString(),
                )
            }
            .sortedBy { it.appName.lowercase() }
    }

    /**
     * Whether this app is worth a Play request: user-installed, or a preinstalled app that has
     * since been updated.
     *
     * A preinstalled app keeps [ApplicationInfo.FLAG_SYSTEM] after Play updates it, so testing that
     * flag alone silently dropped Gmail, Maps, YouTube, Chrome and the Google app — some of the
     * most popular betas there are. [ApplicationInfo.FLAG_UPDATED_SYSTEM_APP] is what separates
     * those from the untouched system image (framework packages, OEM services), which would cost a
     * paced request each for next to no betas.
     */
    private fun isScannable(appInfo: ApplicationInfo): Boolean {
        val flags = appInfo.flags
        return (flags and ApplicationInfo.FLAG_SYSTEM) == 0 || (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }
}
