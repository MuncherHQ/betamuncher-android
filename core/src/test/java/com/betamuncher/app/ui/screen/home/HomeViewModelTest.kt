package com.betamuncher.app.ui.screen.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.remote.EnrollmentResult
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.data.repository.SyncResult
import com.betamuncher.app.data.repository.UserPreferencesRepository
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeViewModelTest {
    private val repository = mockk<BetaRepository>(relaxed = true)
    private val preferences = mockk<UserPreferencesRepository>()
    private val session = mockk<SessionRepository>()
    private val scheduler = mockk<SyncScheduler>(relaxed = true)
    private val enrollment = mockk<BetaEnrollmentService>()
    private val analytics = mockk<AnalyticsManager>(relaxed = true)
    private val visibleApps = MutableStateFlow<List<BetaStatusEntity>>(emptyList())
    private var viewModel: HomeViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { repository.getAllBetaStatusFlow() } returns visibleApps
        coEvery { repository.getAllBetaStatuses() } coAnswers { visibleApps.value }
        coEvery { repository.syncAll(any()) } returns SyncResult(0, 0)
        coEvery { preferences.getHomePreferences() } returns
            UserPreferencesRepository.HomePreferences(null, null, 12)
        every { preferences.inAppEnrollmentEnabled } returns flowOf(true)
        every { preferences.notificationsEnabled } returns flowOf(true)
        coEvery { session.checkLoggedIn() } returns true
    }

    @After
    fun tearDown() {
        viewModel?.viewModelScope?.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `hiding the final visible app clears the home list`() = runTest {
        visibleApps.value = listOf(app("com.visible"))
        val vm = createViewModel()
        advanceUntilIdle()
        coEvery { repository.setHidden("com.visible", true) } coAnswers {
            visibleApps.value = emptyList()
        }

        vm.hideApp("com.visible")
        advanceUntilIdle()

        assertTrue((vm.uiState.value as HomeUiState.Success).apps.isEmpty())
    }

    @Test
    fun `cached refresh keeps the same visible list`() = runTest {
        visibleApps.value = listOf(app("com.visible"))
        val vm = createViewModel()
        advanceUntilIdle()

        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("com.visible"), (vm.uiState.value as HomeUiState.Success).apps.map { it.packageName })
        coVerify(atLeast = 1) { repository.getAllBetaStatuses() }
    }

    @Test
    fun `room updates cannot replace an authentication failure`() = runTest {
        coEvery { session.checkLoggedIn() } returns false
        val vm = createViewModel()
        advanceUntilIdle()

        visibleApps.value = listOf(app("com.visible"))
        advanceUntilIdle()

        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
    }

    @Test
    fun `manual enroll and leave persist verified statuses`() = runTest {
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.Success(BetaStatus.FULL)
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.recordEnrollmentStatus("com.visible", BetaStatus.ENROLLED) }
        coVerify(exactly = 1) { repository.recordEnrollmentStatus("com.visible", BetaStatus.FULL) }
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
    }

    @Test
    fun `batch enroll persists successes including the rate limited retry`() = runTest {
        coEvery { enrollment.enroll("com.first") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.enroll("com.retry") } returnsMany listOf(
            EnrollmentResult.RateLimited,
            EnrollmentResult.Success(BetaStatus.ENROLLED),
        )
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollAll(listOf("com.first", "com.retry"))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.recordEnrollmentStatus("com.first", BetaStatus.ENROLLED) }
        coVerify(exactly = 1) { repository.recordEnrollmentStatus("com.retry", BetaStatus.ENROLLED) }
    }

    @Test
    fun `analytics events never name the app`() = runTest {
        visibleApps.value = listOf(app("com.visible"))
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.Success(BetaStatus.OPEN)
        val vm = createViewModel()
        advanceUntilIdle()

        vm.hideApp("com.visible")
        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()
        vm.enrollAll(listOf("com.visible"))
        advanceUntilIdle()

        verify(exactly = 1) { analytics.capture("app_hidden", null) }
        verify(exactly = 2) { analytics.capture("beta_enrolled", null) }
        verify(exactly = 1) { analytics.capture("beta_left", null) }
        verify(exactly = 0) { analytics.capture(any(), match<Map<String, Any>> { "package" in it }) }
    }

    @Test
    fun `manual enroll routes an expired session to login`() = runTest {
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()

        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
        coVerify(exactly = 0) { repository.recordEnrollmentStatus(any(), any()) }
    }

    @Test
    fun `manual leave routes an expired session to login`() = runTest {
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        advanceUntilIdle()

        vm.leaveApp("com.visible")
        advanceUntilIdle()

        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
    }

    @Test
    fun `batch stops and routes to login when the rate limited retry loses authentication`() = runTest {
        coEvery { enrollment.enroll("com.retry") } returnsMany listOf(
            EnrollmentResult.RateLimited,
            EnrollmentResult.NoCookies,
        )
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollAll(listOf("com.retry", "com.later"))
        advanceUntilIdle()

        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
        coVerify(exactly = 0) { enrollment.enroll("com.later") }
        coVerify(exactly = 0) { repository.recordEnrollmentStatus(any(), any()) }
    }

    @Test
    fun `cancellation while persisting verified enrollment clears the busy flag`() = runTest {
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { repository.recordEnrollmentStatus("com.visible", BetaStatus.ENROLLED) } throws
            CancellationException("Cancelled")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()

        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
    }

    @Test
    fun `cancelling leave during its success delay clears the busy flag`() = runTest {
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.Success(BetaStatus.OPEN)
        val vm = createViewModel()
        advanceUntilIdle()

        vm.leaveApp("com.visible")
        runCurrent()
        assertEquals(setOf("com.visible"), vm.enrollingPackages.value)
        vm.viewModelScope.cancel()
        advanceUntilIdle()

        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
    }

    @Test
    fun `cancelling batch during retry delay clears the busy flag and stops later packages`() = runTest {
        coEvery { enrollment.enroll("com.retry") } returns EnrollmentResult.RateLimited
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollAll(listOf("com.retry", "com.later"))
        runCurrent()
        assertEquals(setOf("com.retry"), vm.enrollingPackages.value)
        vm.viewModelScope.cancel()
        advanceUntilIdle()

        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
        coVerify(exactly = 1) { enrollment.enroll("com.retry") }
        coVerify(exactly = 0) { enrollment.enroll("com.later") }
    }

    @Test
    fun `cancelled refresh does not become an error state`() = runTest {
        coEvery { repository.syncAll(any()) } throws CancellationException("Cancelled")
        val vm = createViewModel()

        advanceUntilIdle()

        assertTrue(vm.uiState.value is HomeUiState.Loading)
    }

    @Test
    fun `authentication loss cancels an active refresh and ignores its late progress`() = runTest {
        val syncCancelled = CompletableDeferred<Unit>()
        coEvery { repository.syncAll(any()) } coAnswers {
            val onProgress = firstArg<(Int, Int) -> Unit>()
            try {
                awaitCancellation()
            } finally {
                syncCancelled.complete(Unit)
                onProgress(1, 1)
            }
        }
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        runCurrent()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()

        assertTrue(syncCancelled.isCompleted)
        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        coVerify(exactly = 0) { repository.getAllBetaStatuses() }
    }

    @Test
    fun `auth loss cancels another active action and ignores its late success`() = runTest {
        val actionCancelled = CompletableDeferred<Unit>()
        coEvery { enrollment.enroll("com.slow") } coAnswers {
            try {
                awaitCancellation()
            } catch (_: CancellationException) {
                actionCancelled.complete(Unit)
                EnrollmentResult.Success(BetaStatus.ENROLLED)
            }
        }
        coEvery { enrollment.leave("com.expired") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        advanceUntilIdle()
        vm.enrollInApp("com.slow")
        runCurrent()

        vm.leaveApp("com.expired")
        advanceUntilIdle()

        assertTrue(actionCancelled.isCompleted)
        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
        coVerify(exactly = 0) { repository.recordEnrollmentStatus(any(), any()) }
    }

    @Test
    fun `duplicate actions do not clear the original package busy state`() = runTest {
        coEvery { enrollment.enroll("com.slow") } coAnswers { awaitCancellation() }
        coEvery { enrollment.leave("com.slow") } returns EnrollmentResult.RateLimited
        val vm = createViewModel()
        advanceUntilIdle()
        vm.enrollInApp("com.slow")
        runCurrent()

        vm.enrollInApp("com.slow")
        vm.leaveApp("com.slow")
        vm.enrollAll(listOf("com.slow"))
        runCurrent()

        assertEquals(setOf("com.slow"), vm.enrollingPackages.value)
        coVerify(exactly = 1) { enrollment.enroll("com.slow") }
        coVerify(exactly = 0) { enrollment.leave("com.slow") }
    }

    @Test
    fun `auth loss cancels a batch waiting between packages`() = runTest {
        coEvery { enrollment.enroll("com.first") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.leave("com.expired") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        advanceUntilIdle()
        vm.enrollAll(listOf("com.first", "com.later"))
        runCurrent()

        vm.leaveApp("com.expired")
        advanceUntilIdle()

        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
        coVerify(exactly = 1) { repository.recordEnrollmentStatus("com.first", BetaStatus.ENROLLED) }
        coVerify(exactly = 0) { enrollment.enroll("com.later") }
    }

    @Test
    fun `refresh auth failure cancels active enrollment and blocks new actions until login`() = runTest {
        val actionCancelled = CompletableDeferred<Unit>()
        coEvery { enrollment.enroll("com.slow") } coAnswers {
            try {
                awaitCancellation()
            } finally {
                actionCancelled.complete(Unit)
            }
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.enrollInApp("com.slow")
        runCurrent()
        coEvery { repository.syncAll(any()) } throws AuthenticationRequiredException()

        vm.refresh()
        advanceUntilIdle()
        vm.enrollInApp("com.later")
        vm.leaveApp("com.later")
        vm.enrollAll(listOf("com.later"))
        advanceUntilIdle()

        assertTrue(actionCancelled.isCompleted)
        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
        coVerify(exactly = 0) { enrollment.enroll("com.later") }
        coVerify(exactly = 0) { enrollment.leave("com.later") }
    }

    private fun createViewModel(): HomeViewModel = HomeViewModel(
        SavedStateHandle(),
        repository,
        preferences,
        session,
        scheduler,
        enrollment,
        analytics,
    ).also { viewModel = it }

    private fun app(packageName: String) = BetaStatusEntity(
        packageName = packageName,
        appName = packageName,
        status = "OPEN",
        checkedAt = 1,
    )
}
