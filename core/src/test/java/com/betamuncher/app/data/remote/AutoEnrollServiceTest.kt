package com.betamuncher.app.data.remote

import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.model.EnrollmentStatus
import com.betamuncher.app.util.AnalyticsManager
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AutoEnrollServiceTest {

    private val enrollmentService = mockk<BetaEnrollmentService>()
    private val betaDao = mockk<BetaDao>()
    private val wishlistDao = mockk<WishlistDao>()
    private val historyStore = mockk<EnrollmentHistoryStore>(relaxed = true)
    private val analyticsManager = mockk<AnalyticsManager>(relaxed = true)

    private lateinit var service: AutoEnrollService

    @Before
    fun setUp() {
        coEvery { betaDao.getByPackage(any()) } returns null
        coEvery { wishlistDao.getByPackage(any()) } returns null
        coEvery { historyStore.record(any(), any(), any()) } just Runs
        service = AutoEnrollService(
            enrollmentService,
            betaDao,
            wishlistDao,
            historyStore,
            analyticsManager,
        )
    }

    @Test
    fun `a successful enrollment is recorded in history`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.Success
        coEvery { betaDao.getByPackage("com.a") } returns betaStatus("com.a", "App A")

        val result = service.enroll("com.a")

        assertTrue(result.isSuccess)
        coVerify { historyStore.record("com.a", "App A", EnrollmentStatus.ENROLLED) }
    }

    @Test
    fun `an app name is taken from the wishlist when it is not installed`() = runTest {
        // Wishlist entries name apps that are not installed, so beta_status has no row for them.
        coEvery { enrollmentService.enroll("com.wish") } returns EnrollmentResult.Success
        coEvery { wishlistDao.getByPackage("com.wish") } returns
            WishlistEntity(packageName = "com.wish", appName = "Wished App", addedAt = 1)

        service.enroll("com.wish")

        coVerify { historyStore.record("com.wish", "Wished App", EnrollmentStatus.ENROLLED) }
    }

    @Test
    fun `an unknown app falls back to its package name rather than blank`() = runTest {
        coEvery { enrollmentService.enroll("com.mystery") } returns EnrollmentResult.Success

        service.enroll("com.mystery")

        coVerify { historyStore.record("com.mystery", "com.mystery", EnrollmentStatus.ENROLLED) }
    }

    @Test
    fun `a failed enrollment is not recorded in history`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.Error("nope")

        val result = service.enroll("com.a")

        assertTrue(result.isFailure)
        coVerify(exactly = 0) { historyStore.record(any(), any(), any()) }
    }

    @Test
    fun `rate limiting surfaces as a failure, not a silent success`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.RateLimited

        assertTrue(service.enroll("com.a").isFailure)
        coVerify(exactly = 0) { historyStore.record(any(), any(), any()) }
    }

    private fun betaStatus(pkg: String, name: String) = BetaStatusEntity(
        packageName = pkg,
        appName = name,
        status = "OPEN",
        checkedAt = 0L,
    )
}
