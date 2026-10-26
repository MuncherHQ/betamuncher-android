package com.betamuncher.app.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.util.DemoMode
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppRepositoryTest {

    private lateinit var context: Context
    private lateinit var repository: AppRepository

    @Before
    fun setUp() {
        // Demo mode short-circuits the PackageManager query; keep it off whatever ran before.
        DemoMode.reset()
        context = ApplicationProvider.getApplicationContext()
        repository = AppRepository(context)
    }

    @After
    fun tearDown() {
        DemoMode.reset()
    }

    @Test
    fun `user-installed apps are scanned`() = runTest {
        install("com.example.user", flags = 0)

        assertTrue("com.example.user" in scannedPackages())
    }

    /**
     * A preinstalled app that Play has updated keeps FLAG_SYSTEM. Filtering on that flag alone is
     * what hid Gmail, Maps, YouTube and Chrome — some of the most popular betas — from every scan.
     */
    @Test
    fun `preinstalled apps that have been updated are scanned`() = runTest {
        install("com.google.android.gm", flags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)

        assertTrue("com.google.android.gm" in scannedPackages())
    }

    @Test
    fun `untouched system image apps are not scanned`() = runTest {
        install("com.android.pristine", flags = ApplicationInfo.FLAG_SYSTEM)

        assertFalse("com.android.pristine" in scannedPackages())
    }

    @Test
    fun `the app never scans itself`() = runTest {
        // Installed explicitly with user-app flags so the only thing excluding it is the self check.
        install(context.packageName, flags = 0)

        assertFalse(context.packageName in scannedPackages())
    }

    private suspend fun scannedPackages(): Set<String> = repository.getInstalledUserApps().map { it.packageName }.toSet()

    private fun install(packageName: String, flags: Int) {
        val info = PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                this.flags = flags
                nonLocalizedLabel = packageName
            }
        }
        shadowOf(context.packageManager).installPackage(info)
    }
}
