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
            .filter { appInfo ->
                (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
                    appInfo.packageName != context.packageName
            }
            .map { appInfo ->
                InstalledApp(
                    packageName = appInfo.packageName,
                    appName = pm.getApplicationLabel(appInfo).toString(),
                )
            }
            .sortedBy { it.appName.lowercase() }
    }
}
