package com.betamuncher.app.ui.screen.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.data.repository.SyncResult
import com.betamuncher.app.data.repository.UserPreferencesRepository
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.NotificationHelper
import com.betamuncher.app.worker.SyncScheduler
import com.betamuncher.core.R
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class HomeViewModelWatchlistTest {
    private val repository = mockk<BetaRepository>(relaxed = true)
    private val preferences = mockk<UserPreferencesRepository>()
    private val session = mockk<SessionRepository>()
    private val scheduler = mockk<SyncScheduler>(relaxed = true)
    private val enrollment = mockk<BetaEnrollmentService>()
    private val history = mockk<EnrollmentHistoryStore>(relaxed = true)
    private val alerts = mockk<NotificationHelper>()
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
    fun `the hourly check runs only while the watchlist has entries`() = runTest {
        visibleApps.value = listOf(app("com.full"))
        val vm = createViewModel()
        advanceUntilIdle()
        verify(exactly = 0) { scheduler.scheduleWatchedSync() }

        watched.value = setOf("com.full", "com.not.installed")
        advanceUntilIdle()
        assertTrue((vm.uiState.value as HomeUiState.Success).apps.single().isWatched)
        verify(exactly = 1) { scheduler.scheduleWatchedSync() }

        // Not on Home, but still waiting.
        watched.value = setOf("com.not.installed")
        advanceUntilIdle()
        verify(exactly = 1) { scheduler.cancelWatchedSync() }

        watched.value = emptySet()
        advanceUntilIdle()
        verify(exactly = 2) { scheduler.cancelWatchedSync() }
    }

    @Test
    fun `watching says so, and says when alerts are off`() = runTest {
        visibleApps.value = listOf(app("com.full", "Full App"))
        every { alerts.canShowBetaAlerts() } returns true
        val notifications = MutableStateFlow(true)
        every { preferences.notificationsEnabled } returns notifications
        val vm = createViewModel()
        val messages = collectMessages(vm)
        advanceUntilIdle()

        vm.setWatched("com.full", true)
        advanceUntilIdle()
        every { alerts.canShowBetaAlerts() } returns false
        vm.setWatched("com.full", true)
        advanceUntilIdle()
        notifications.value = false
        advanceUntilIdle()
        vm.setWatched("com.full", true)
        vm.setWatched("com.full", false)
        advanceUntilIdle()

        coVerify(exactly = 3) { repository.setWatched("com.full", true) }
        coVerify(exactly = 1) { repository.setWatched("com.full", false) }
        assertEquals(
            listOf(
                R.string.home_message_watched,
                R.string.home_message_watched_notifications_off,
                R.string.home_message_watched_notifications_off,
                R.string.home_message_unwatched,
            ).map { UiMessage.Resource(it, listOf("Full App")) },
            messages,
        )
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
        alerts,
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
