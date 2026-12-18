package com.betamuncher.app.ui.screen.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.BetaCheckUnavailableException
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.remote.EnrollmentResult
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.data.repository.SyncResult
import com.betamuncher.app.data.repository.UserPreferencesRepository
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import com.betamuncher.core.R
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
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
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    private val history = mockk<EnrollmentHistoryStore>(relaxed = true)
    private val analytics = mockk<AnalyticsManager>(relaxed = true)
    private val visibleApps = MutableStateFlow<List<BetaStatusEntity>>(emptyList())
    private val watched = MutableStateFlow<Set<String>>(emptySet())
    private var viewModel: HomeViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { repository.getAllBetaStatusFlow() } returns visibleApps
        every { repository.getWatchedPackagesFlow() } returns watched
        coEvery { repository.getAllBetaStatuses() } coAnswers { visibleApps.value }
        coEvery { repository.syncAll(any()) } returns SyncResult(0, 0)
        coEvery { preferences.getHomePreferences() } returns
            UserPreferencesRepository.HomePreferences(null, null, 12)
        every { preferences.inAppEnrollmentEnabled } returns flowOf(true)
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
    }

    @Test
    fun `refreshing with a list on screen keeps it and reports progress beside it`() = runTest {
        visibleApps.value = listOf(app("com.visible"))
        val vm = createViewModel()
        advanceUntilIdle()
        vm.updateSearchQuery("vis")
        val scanFinished = CompletableDeferred<Unit>()
        coEvery { repository.syncAll(any()) } coAnswers {
            firstArg<(Int, Int) -> Unit>()(1, 4)
            scanFinished.await()
            SyncResult(0, 0)
        }
        val states = mutableListOf<HomeUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.toList(states) }

        vm.refresh()
        advanceUntilIdle()

        assertEquals(RefreshProgress(checked = 1, total = 4), vm.refreshProgress.value)
        scanFinished.complete(Unit)
        advanceUntilIdle()

        assertTrue(states.all { it is HomeUiState.Success })
        assertEquals("vis", (vm.uiState.value as HomeUiState.Success).searchQuery)
        assertNull(vm.refreshProgress.value)
    }

    @Test
    fun `rows the scan persists appear while it is still running`() = runTest {
        val scanFinished = CompletableDeferred<Unit>()
        coEvery { repository.syncAll(any()) } coAnswers {
            val onProgress = firstArg<(Int, Int) -> Unit>()
            visibleApps.value = listOf(app("com.first"))
            onProgress(25, 50)
            scanFinished.await()
            visibleApps.value = listOf(app("com.first"), app("com.second"))
            onProgress(50, 50)
            SyncResult(0, 0)
        }
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(listOf("com.first"), (vm.uiState.value as HomeUiState.Success).apps.map { it.packageName })
        assertEquals(RefreshProgress(checked = 25, total = 50), vm.refreshProgress.value)

        scanFinished.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("com.first", "com.second"), (vm.uiState.value as HomeUiState.Success).apps.map { it.packageName })
        assertNull(vm.refreshProgress.value)
    }

    @Test
    fun `a first load with nothing cached shows the full screen loader with progress`() = runTest {
        val scanFinished = CompletableDeferred<Unit>()
        coEvery { repository.syncAll(any()) } coAnswers {
            firstArg<(Int, Int) -> Unit>()(3, 10)
            scanFinished.await()
            SyncResult(0, 0)
        }
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(HomeUiState.Loading, vm.uiState.value)
        assertEquals(RefreshProgress(checked = 3, total = 10), vm.refreshProgress.value)

        scanFinished.complete(Unit)
        advanceUntilIdle()

        assertTrue((vm.uiState.value as HomeUiState.Success).apps.isEmpty())
        assertNull(vm.refreshProgress.value)
    }

    @Test
    fun `a first load that finds everything cached reaches the list without a room emission`() = runTest {
        // Holding the preference read keeps the Room collector from starting, as when its first
        // emission arrives after a scan that had nothing to write.
        val preferencesLoaded = CompletableDeferred<Unit>()
        coEvery { preferences.getHomePreferences() } coAnswers {
            preferencesLoaded.await()
            UserPreferencesRepository.HomePreferences(null, null, 12)
        }
        visibleApps.value = listOf(app("com.cached"))
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(listOf("com.cached"), (vm.uiState.value as HomeUiState.Success).apps.map { it.packageName })
        coVerify(exactly = 1) { repository.getAllBetaStatuses() }
    }

    @Test
    fun `a failed rescan keeps the list and reports the failure as a message`() = runTest {
        visibleApps.value = listOf(app("com.visible"))
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()
        coEvery { repository.syncAll(any()) } throws IllegalStateException("Play is down")

        vm.refresh()
        advanceUntilIdle()

        assertEquals(listOf("com.visible"), (vm.uiState.value as HomeUiState.Success).apps.map { it.packageName })
        assertEquals(listOf(UiMessage.Plain("Play is down")), messages)
        assertNull(vm.refreshProgress.value)
    }

    @Test
    fun `a failed first load with nothing to show is a full screen error`() = runTest {
        coEvery { repository.syncAll(any()) } throws IllegalStateException()
        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(HomeUiState.Error(UiMessage.Resource(R.string.home_error_check_failed)), vm.uiState.value)
        assertNull(vm.refreshProgress.value)
    }

    @Test
    fun `verified actions update their rows without rescanning`() = runTest {
        visibleApps.value = listOf(app("com.visible"))
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.Success(BetaStatus.OPEN)
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()
        vm.enrollAll(listOf("com.visible"))
        advanceUntilIdle()

        // Only the scan from init: each verified status reaches the list through Room.
        coVerify(exactly = 1) { repository.syncAll(any()) }
        assertTrue(vm.uiState.value is HomeUiState.Success)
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
    fun `manual actions report outcomes as string resources`() = runTest {
        coEvery { enrollment.enroll("com.visible") } returnsMany listOf(
            EnrollmentResult.Success(BetaStatus.ENROLLED),
            EnrollmentResult.RateLimited,
        )
        coEvery { enrollment.leave("com.visible") } returnsMany listOf(
            EnrollmentResult.Success(BetaStatus.OPEN),
            EnrollmentResult.Error("Play said no"),
        )
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()
        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()

        assertEquals(
            listOf(
                UiMessage.Resource(R.string.home_message_batch_enrolled, listOf("com.visible")),
                UiMessage.Resource(R.string.home_message_left_open, listOf("com.visible")),
                UiMessage.Resource(R.string.home_message_rate_limited),
                // A failed in-app action always offers the Play page as the way to finish by hand.
                UiMessage.WithPlayPage(
                    UiMessage.Resource(R.string.home_message_batch_error, listOf("com.visible", "Play said no")),
                    "com.visible",
                ),
            ),
            messages,
        )
    }

    @Test
    fun `enroll all names each app by its display name`() = runTest {
        visibleApps.value = listOf(app("com.first", "First App"), app("com.second", "Second App"), app("com.third", "Third App"))
        coEvery { enrollment.enroll("com.first") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.enroll("com.second") } returns EnrollmentResult.Error("Play said no")
        coEvery { enrollment.enroll("com.third") } returns EnrollmentResult.RateLimited
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.enrollAll(listOf("com.first", "com.second", "com.third"))
        advanceUntilIdle()

        assertEquals(
            listOf(
                UiMessage.Resource(R.string.home_message_batch_enrolled, listOf("First App")),
                UiMessage.Resource(R.string.home_message_batch_error, listOf("Second App", "Play said no")),
                UiMessage.Resource(R.string.home_message_batch_retry_failed, listOf("Third App")),
            ),
            messages,
        )
    }

    @Test
    fun `enroll all reports progress until the last app is done`() = runTest {
        coEvery { enrollment.enroll(any()) } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        val vm = createViewModel()
        advanceUntilIdle()
        val progress = mutableListOf<RefreshProgress?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.enrollAllProgress.toList(progress) }

        vm.enrollAll(listOf("com.first", "com.second"))
        runCurrent()
        vm.enrollAll(listOf("com.first", "com.second"))
        advanceUntilIdle()

        assertEquals(listOf(null, RefreshProgress(0, 2), RefreshProgress(1, 2)), progress.take(3))
        assertNull(vm.enrollAllProgress.value)
        coVerify(exactly = 1) { enrollment.enroll("com.first") }
        coVerify(exactly = 1) { enrollment.enroll("com.second") }
    }

    @Test
    fun `an expired session clears the enroll all progress`() = runTest {
        coEvery { enrollment.enroll("com.first") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollAll(listOf("com.first", "com.later"))
        advanceUntilIdle()

        assertNull(vm.enrollAllProgress.value)
    }

    @Test
    fun `an expired session is reported as a string resource`() = runTest {
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()

        assertEquals(listOf(UiMessage.Resource(R.string.home_message_auth_required)), messages)
    }

    @Test
    fun `verified manual actions are recorded in enrollment history by display name`() = runTest {
        visibleApps.value = listOf(app("com.visible", "Visible App"))
        coEvery { enrollment.enroll("com.visible") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.Success(BetaStatus.FULL)
        coEvery { enrollment.enroll("com.unlisted") } returns EnrollmentResult.Success(BetaStatus.ENROLLED)
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()
        vm.enrollAll(listOf("com.unlisted"))
        advanceUntilIdle()

        coVerifyOrder {
            history.record("com.visible", "Visible App", EnrollmentStatus.ENROLLED, EnrollmentSource.MANUAL)
            history.record("com.visible", "Visible App", EnrollmentStatus.LEFT, EnrollmentSource.MANUAL)
            // A package missing from the list falls back to its name rather than a blank row.
            history.record("com.unlisted", "com.unlisted", EnrollmentStatus.ENROLLED, EnrollmentSource.MANUAL)
        }
    }

    @Test
    fun `unverified manual actions leave enrollment history alone`() = runTest {
        coEvery { enrollment.enroll("com.visible") } returnsMany listOf(
            EnrollmentResult.Error("Play said no"),
            EnrollmentResult.RateLimited,
        )
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.NoCookies
        val vm = createViewModel()
        advanceUntilIdle()

        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.enrollInApp("com.visible")
        advanceUntilIdle()
        vm.leaveApp("com.visible")
        advanceUntilIdle()

        coVerify(exactly = 0) { history.record(any(), any(), any(), any()) }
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
    fun `cancelling leave while it persists its result clears the busy flag`() = runTest {
        coEvery { enrollment.leave("com.visible") } returns EnrollmentResult.Success(BetaStatus.OPEN)
        coEvery { repository.recordEnrollmentStatus("com.visible", BetaStatus.OPEN) } coAnswers { awaitCancellation() }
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
        assertNull(vm.refreshProgress.value)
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

    @Test
    fun `returning from the play page rechecks the app and confirms a join`() = runTest {
        coEvery { repository.recheck("com.joined") } returns BetaStatus.ENROLLED
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.recheckApp("com.joined")
        advanceUntilIdle()

        assertEquals(listOf(UiMessage.Resource(R.string.home_message_batch_enrolled, listOf("com.joined"))), messages)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
    }

    @Test
    fun `returning from the play page without a change says nothing`() = runTest {
        coEvery { repository.recheck("com.same") } returns null
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.recheckApp("com.same")
        advanceUntilIdle()

        assertTrue(messages.isEmpty())
    }

    @Test
    fun `a recheck that gets no answer reports it and clears the busy state`() = runTest {
        coEvery { repository.recheck("com.offline") } throws BetaCheckUnavailableException("com.offline", "network error")
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.recheckApp("com.offline")
        advanceUntilIdle()

        assertEquals(listOf(UiMessage.Resource(R.string.home_error_check_failed)), messages)
        assertEquals(emptySet<String>(), vm.enrollingPackages.value)
    }

    @Test
    fun `a recheck that finds the session expired sends the user to login`() = runTest {
        coEvery { repository.recheck("com.expired") } throws AuthenticationRequiredException()
        val vm = createViewModel()
        advanceUntilIdle()

        vm.recheckApp("com.expired")
        advanceUntilIdle()

        assertEquals(HomeUiState.NeedAuth, vm.uiState.value)
    }

    private fun createViewModel(): HomeViewModel = HomeViewModel(
        SavedStateHandle(),
        repository,
        preferences,
        session,
        scheduler,
        enrollment,
        history,
        analytics,
        mockk { every { canShowBetaAlerts() } returns true },
    ).also { viewModel = it }

    /** Collects every snackbar message for the rest of the test, as it is sent. */
    private fun TestScope.collectMessages(vm: HomeViewModel): List<UiMessage> {
        val messages = mutableListOf<UiMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.toList(messages) }
        return messages
    }

    private fun app(packageName: String, appName: String = packageName) = BetaStatusEntity(
        packageName = packageName,
        appName = appName,
        status = "OPEN",
        checkedAt = 1,
    )
}
