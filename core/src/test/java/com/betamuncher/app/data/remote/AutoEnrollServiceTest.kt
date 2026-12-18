package com.betamuncher.app.data.remote

import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.util.AnalyticsManager
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoEnrollServiceTest {

    private val enrollmentService = mockk<BetaEnrollmentService>()
    private val betaDao = mockk<BetaDao>()
    private val wishlistDao = mockk<WishlistDao>()
    private val historyStore = mockk<EnrollmentHistoryStore>(relaxed = true)
    private val analyticsManager = mockk<AnalyticsManager>(relaxed = true)
    private val betaRepository = mockk<BetaRepository>(relaxed = true)

    private lateinit var service: AutoEnrollService

    @Before
    fun setUp() {
        coEvery { betaDao.getByPackage(any()) } returns null
        coEvery { wishlistDao.getByPackage(any()) } returns null
        coEvery { historyStore.record(any(), any(), any(), any()) } just Runs
        service = AutoEnrollService(
            enrollmentService,
            betaDao,
            wishlistDao,
            historyStore,
            analyticsManager,
            betaRepository,
        )
    }

    @Test
    fun `a successful enrollment is recorded in history`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { betaDao.getByPackage("com.a") } returns betaStatus("com.a", "App A")

        val result = service.enroll("com.a")

        assertTrue(result.isSuccess)
        coVerify { betaRepository.recordEnrollmentStatus("com.a", BetaStatus.ENROLLED) }
        coVerify { historyStore.record("com.a", "App A", EnrollmentStatus.ENROLLED, EnrollmentSource.AUTOMATIC) }
    }

    @Test
    fun `the completion event does not name the enrolled app`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)

        service.enroll("com.a")

        verify(exactly = 1) { analyticsManager.capture("auto_enroll_completed", null) }
        verify(exactly = 0) { analyticsManager.capture(any(), match<Map<String, Any>> { "package" in it }) }
    }

    @Test
    fun `an app name is taken from the wishlist when it is not installed`() = runTest {
        // Wishlist entries name apps that are not installed, so beta_status has no row for them.
        coEvery { enrollmentService.enroll("com.wish") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { wishlistDao.getByPackage("com.wish") } returns
            WishlistEntity(packageName = "com.wish", appName = "Wished App", addedAt = 1)
        // Recording the join takes the entry off the list.
        coEvery { betaRepository.recordEnrollmentStatus("com.wish", any()) } coAnswers {
            coEvery { wishlistDao.getByPackage("com.wish") } returns null
        }

        service.enroll("com.wish")

        coVerify { historyStore.record("com.wish", "Wished App", EnrollmentStatus.ENROLLED) }
    }

    @Test
    fun `an unknown app falls back to its package name rather than blank`() = runTest {
        coEvery { enrollmentService.enroll("com.mystery") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)

        service.enroll("com.mystery")

        coVerify { historyStore.record("com.mystery", "com.mystery", EnrollmentStatus.ENROLLED) }
    }

    @Test
    fun `a failed enrollment is not recorded in history`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.Error("nope")

        val result = service.enroll("com.a")

        assertTrue(result.isFailure)
        coVerify(exactly = 0) { betaRepository.recordEnrollmentStatus(any(), any()) }
        coVerify(exactly = 0) { historyStore.record(any(), any(), any(), any()) }
    }

    @Test
    fun `withdrawing eligibility during backoff stops the retry`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.RateLimited
        var attempts = 0

        val result = service.enroll("com.a") { ++attempts == 1 }

        assertTrue(result.isFailure)
        coVerify(exactly = 1) { enrollmentService.enroll("com.a") }
    }

    @Test
    fun `rate limiting surfaces as a failure, not a silent success`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.RateLimited

        val result = service.enroll("com.a")

        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals("Rate limited", result.exceptionOrNull()?.message)
        coVerify(exactly = 2) { enrollmentService.enroll("com.a") }
        coVerify(exactly = 0) { betaRepository.recordEnrollmentStatus(any(), any()) }
        coVerify(exactly = 0) { historyStore.record(any(), any(), any(), any()) }
    }

    @Test
    fun `rate limited enrollment waits for derived backoff and records one successful retry`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returnsMany listOf(
            EnrollmentResult.RateLimited,
            EnrollmentResult.Success(BetaStatus.ENROLLED),
        )
        val startedAt = testScheduler.currentTime

        val result = service.enroll("com.a")

        assertTrue(result.isSuccess)
        assertEquals(BetaEnrollmentService.RATE_LIMIT_RETRY_BACKOFF_MS, testScheduler.currentTime - startedAt)
        coVerify(exactly = 2) { enrollmentService.enroll("com.a") }
        coVerify(exactly = 1) { betaRepository.recordEnrollmentStatus("com.a", BetaStatus.ENROLLED) }
        coVerify(exactly = 1) { historyStore.record("com.a", "com.a", EnrollmentStatus.ENROLLED) }
    }

    @Test
    fun `retry auth failure preserves its failure without recording a successful enrollment`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returnsMany listOf(
            EnrollmentResult.RateLimited,
            EnrollmentResult.NoCookies,
        )

        val result = service.enroll("com.a")

        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals("Authentication required", result.exceptionOrNull()?.message)
        coVerify(exactly = 2) { enrollmentService.enroll("com.a") }
        coVerify(exactly = 0) { betaRepository.recordEnrollmentStatus(any(), any()) }
        coVerify(exactly = 0) { historyStore.record(any(), any(), any(), any()) }
    }

    @Test
    fun `cancellation during retry backoff prevents another action and all success writes`() = runTest {
        coEvery { enrollmentService.enroll("com.a") } returns EnrollmentResult.RateLimited
        val action = async { service.enroll("com.a") }
        runCurrent()

        action.cancelAndJoin()

        assertTrue(action.isCancelled)
        coVerify(exactly = 1) { enrollmentService.enroll("com.a") }
        coVerify(exactly = 0) { betaRepository.recordEnrollmentStatus(any(), any()) }
        coVerify(exactly = 0) { historyStore.record(any(), any(), any(), any()) }
    }

    private fun betaStatus(pkg: String, name: String) = BetaStatusEntity(
        packageName = pkg,
        appName = name,
        status = "OPEN",
        checkedAt = 0L,
    )
}
