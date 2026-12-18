package com.betamuncher.app.ui.screen.home

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.EnrollmentHistoryStore
import com.betamuncher.app.data.local.PreferenceDefaults
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import com.betamuncher.app.data.model.SortOption
import com.betamuncher.app.data.model.toBetaStatusOrUnknown
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.BetaCheckUnavailableException
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.remote.EnrollmentResult
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.data.repository.UserPreferencesRepository
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.DemoMode
import com.betamuncher.app.util.NotificationHelper
import com.betamuncher.app.worker.SyncScheduler
import com.betamuncher.core.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

enum class ViewMode { LIST, GRID }

/** Progress of a running scan. [total] is 0 until the scan knows how many apps it will check. */
data class RefreshProgress(val checked: Int, val total: Int) {
    val fraction: Float get() = if (total > 0) checked.toFloat() / total else 0f
}

sealed interface HomeUiState {
    /** Nothing to show yet. A scan's progress is in [HomeViewModel.refreshProgress], not here. */
    data object Loading : HomeUiState

    data class Success(
        val apps: List<AppWithBeta>,
        val searchQuery: String = "",
        val selectedStatuses: Set<BetaStatus> = emptySet(),
        val sortOption: SortOption = SortOption.STATUS,
        val viewMode: ViewMode = ViewMode.LIST,
    ) : HomeUiState {
        // Cached on first access per instance — data class copy() creates a new instance,
        // so this recalculates only when state actually changes (not on every recomposition read).
        val filteredApps: List<AppWithBeta> by lazy {
            val filtered = apps.filter { app ->
                val matchesSearch = searchQuery.isBlank() ||
                    app.appName.contains(searchQuery, ignoreCase = true) ||
                    app.packageName.contains(searchQuery, ignoreCase = true)
                val matchesStatus = selectedStatuses.isEmpty() ||
                    app.status in selectedStatuses
                matchesSearch && matchesStatus
            }
            when (sortOption) {
                SortOption.STATUS -> filtered.sortedWith(
                    compareBy<AppWithBeta> { it.status.ordinal }
                        .thenBy { it.appName.lowercase() },
                )

                SortOption.NAME_ASC -> filtered.sortedBy { it.appName.lowercase() }

                SortOption.NAME_DESC -> filtered.sortedByDescending { it.appName.lowercase() }

                SortOption.RECENTLY_CHECKED -> filtered.sortedByDescending { it.checkedAt }
            }
        }
    }

    data object NeedAuth : HomeUiState
    data class Error(val message: UiMessage) : HomeUiState
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val betaRepository: BetaRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val sessionRepository: SessionRepository,
    private val syncScheduler: SyncScheduler,
    private val enrollmentService: BetaEnrollmentService,
    private val enrollmentHistoryStore: EnrollmentHistoryStore,
    private val analyticsManager: AnalyticsManager,
    private val notificationHelper: NotificationHelper,
) : ViewModel() {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /**
     * Non-null while a scan runs. Kept apart from [uiState] so progress ticks never replace the
     * list with a loader, and never rebuild [HomeUiState.Success] (and its filtered list) per app.
     */
    private val _refreshProgress = MutableStateFlow<RefreshProgress?>(null)
    val refreshProgress: StateFlow<RefreshProgress?> = _refreshProgress.asStateFlow()

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)

    /** One-shot snackbar messages. */
    val messages: Flow<UiMessage> = _messages.receiveAsFlow()

    /** Packages currently being enrolled/left */
    private val _enrollingPackages = MutableStateFlow<Set<String>>(emptySet())
    val enrollingPackages: StateFlow<Set<String>> = _enrollingPackages.asStateFlow()

    /** Non-null while "Enroll all" runs. It takes over 5 s per app, so it needs more than row spinners. */
    private val _enrollAllProgress = MutableStateFlow<RefreshProgress?>(null)
    val enrollAllProgress: StateFlow<RefreshProgress?> = _enrollAllProgress.asStateFlow()

    // Fix 15: In-app enrollment preference exposed from ViewModel
    private val _inAppEnrollmentEnabled = MutableStateFlow(PreferenceDefaults.IN_APP_ENROLLMENT)
    val inAppEnrollmentEnabled: StateFlow<Boolean> = _inAppEnrollmentEnabled.asStateFlow()

    private var initialSortOption = SortOption.STATUS
    private var initialViewMode = ViewMode.LIST
    private var refreshJob: Job? = null
    private val enrollmentJobs = mutableSetOf<Job>()

    init {
        // Load preferences FIRST, then start Room observer — prevents race where
        // Room emits cached data before sort/view prefs are loaded.
        viewModelScope.launch {
            val prefs = userPreferencesRepository.getHomePreferences()
            initialSortOption = prefs.sortOption?.let {
                try {
                    SortOption.valueOf(it)
                } catch (_: Exception) {
                    null
                }
            } ?: SortOption.STATUS
            initialViewMode = prefs.viewMode?.let {
                try {
                    ViewMode.valueOf(it)
                } catch (_: Exception) {
                    null
                }
            } ?: ViewMode.LIST

            syncScheduler.schedulePeriodicSync(prefs.checkIntervalHours)

            // Now that prefs are loaded, start observing Room
            combine(
                betaRepository.getAllBetaStatusFlow(),
                betaRepository.getWatchedPackagesFlow(),
            ) { entities, watched -> entities.map { it.toAppWithBeta(isWatched = it.packageName in watched) } }
                .collect { apps ->
                    val current = _uiState.value
                    // Empty is a real update when the last visible app is hidden. Preserve
                    // auth/error states and let refresh finish the initial empty loading state.
                    if (current is HomeUiState.Success ||
                        (apps.isNotEmpty() && current is HomeUiState.Loading)
                    ) {
                        _uiState.value = if (current is HomeUiState.Success) {
                            current.copy(apps = apps)
                        } else {
                            restoredSuccess(apps)
                        }
                    }
                }
        }

        // Observe in-app enrollment preference
        viewModelScope.launch {
            userPreferencesRepository.inAppEnrollmentEnabled
                .collect { _inAppEnrollmentEnabled.value = it }
        }

        // The hourly check exists only while the Watchlist has entries. Following the list rather
        // than the bell also covers changes from the Watchlist screen and apps joined since.
        viewModelScope.launch {
            betaRepository.getWatchedPackagesFlow()
                .map { it.isNotEmpty() }
                .distinctUntilChanged()
                .collect { watching ->
                    SyncScheduler.openingsMutex.withLock {
                        if (watching) syncScheduler.scheduleWatchedSync() else syncScheduler.cancelWatchedSync()
                    }
                }
        }

        // Trigger initial sync
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // checkLoggedIn() (not isLoggedIn()) — this is an EncryptedSharedPreferences read,
            // and refresh() is called from init on the main thread. The blocking variant is a
            // StrictMode disk-read violation there.
            // Demo mode (debug only) never stores a session by design, so it must not be read as
            // a lost one; IS_SUPPORTED is a const false in release, folding this to the plain check.
            val demo = DemoMode.IS_SUPPORTED && DemoMode.isActive
            if (!demo && !sessionRepository.checkLoggedIn()) {
                authenticationRequired()
                return@launch
            }

            // Only a screen with nothing to show gets the full-screen loader. A list already on
            // screen stays, with its scroll position, search and filters, while the scan reports
            // progress beside it and Room updates the rows as the scan persists them.
            if (_uiState.value !is HomeUiState.Success) _uiState.value = HomeUiState.Loading
            _refreshProgress.value = RefreshProgress(checked = 0, total = 0)
            try {
                val refreshContext = coroutineContext
                betaRepository.syncAll { checked, total ->
                    // A Play callback may arrive after enrollment invalidated this session. The
                    // check runs inside update so a racing cancellation retries into the throw.
                    _refreshProgress.update {
                        refreshContext.ensureActive()
                        RefreshProgress(checked, total)
                    }
                }
                // Still nothing on screen: Room's first emission was empty or has not arrived, and
                // a scan that found everything cached writes nothing to make it emit again.
                // Read the current rows directly rather than leave the loader up.
                if (_uiState.value is HomeUiState.Loading) {
                    val watched = betaRepository.getWatchedPackagesFlow().first()
                    _uiState.value = restoredSuccess(
                        betaRepository.getAllBetaStatuses().map { it.toAppWithBeta(isWatched = it.packageName in watched) },
                    )
                }
                val currentState = _uiState.value
                if (currentState is HomeUiState.Success) {
                    analyticsManager.capture(
                        "sync_completed",
                        mapOf(
                            "app_count" to currentState.apps.size,
                            "open_count" to currentState.apps.count { it.status == BetaStatus.OPEN },
                        ),
                    )
                    analyticsManager.addBreadcrumb("Sync completed: ${currentState.apps.size} apps", "sync")
                }
            } catch (_: AuthenticationRequiredException) {
                authenticationRequired()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message?.let { UiMessage.Plain(it) } ?: UiMessage.Resource(R.string.home_error_check_failed)
                // A failed rescan does not make the rows on screen wrong, so it must not take
                // them away either; only a screen with nothing to show becomes the error.
                if (_uiState.value is HomeUiState.Success) {
                    _messages.send(message)
                } else {
                    _uiState.value = HomeUiState.Error(message)
                }
            } finally {
                // A cancelled scan leaves the indicator to whoever cancelled it: a newer refresh
                // has already claimed it, and an expired session clears it itself.
                if (isActive) _refreshProgress.value = null
            }
        }
    }

    // Fix 18: Persist search query to SavedStateHandle
    fun updateSearchQuery(query: String) {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            savedStateHandle[KEY_SEARCH_QUERY] = query
            _uiState.value = current.copy(searchQuery = query)
        }
    }

    // Fix 18: Persist status filters to SavedStateHandle
    fun toggleStatusFilter(status: BetaStatus) {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            val newSet = if (status in current.selectedStatuses) {
                current.selectedStatuses - status
            } else {
                current.selectedStatuses + status
            }
            savedStateHandle[KEY_SELECTED_STATUSES] = newSet.map { it.name }.toTypedArray()
            _uiState.value = current.copy(selectedStatuses = newSet)
        }
    }

    fun setSortOption(option: SortOption) {
        initialSortOption = option
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            _uiState.value = current.copy(sortOption = option)
        }
        viewModelScope.launch {
            userPreferencesRepository.setSortOption(option.name)
        }
    }

    fun toggleViewMode() {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            val newMode = if (current.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
            initialViewMode = newMode
            _uiState.value = current.copy(viewMode = newMode)
            viewModelScope.launch {
                userPreferencesRepository.setViewMode(newMode.name)
            }
        }
    }

    fun hideApp(packageName: String) {
        viewModelScope.launch {
            betaRepository.setHidden(packageName, true)
            // No package property here or on any other event: the opt-in promises anonymous usage
            // data, and package names under a persistent ID would profile the user's apps —
            // including the ones they just chose to hide.
            analyticsManager.capture("app_hidden")
        }
    }

    fun setWatched(packageName: String, watched: Boolean) {
        viewModelScope.launch {
            betaRepository.setWatched(packageName, watched)
            val message = when {
                !watched -> R.string.home_message_unwatched

                userPreferencesRepository.notificationsEnabled.first() && notificationHelper.canShowBetaAlerts() ->
                    R.string.home_message_watched

                else -> R.string.home_message_watched_notifications_off
            }
            _messages.send(UiMessage.Resource(message, listOf(displayName(packageName))))
        }
    }

    fun enrollInApp(packageName: String) {
        launchEnrollment {
            if (packageName in _enrollingPackages.value) return@launchEnrollment
            // Fix 16: Atomic update
            _enrollingPackages.update { it + packageName }
            try {
                val result = enrollmentService.enroll(packageName)
                coroutineContext.ensureActive()
                publishOutcome(packageName, result, singleEnrollOutcome(packageName, displayName(packageName)))
            } finally {
                _enrollingPackages.update { it - packageName }
            }
        }
    }

    fun leaveApp(packageName: String) {
        launchEnrollment {
            if (packageName in _enrollingPackages.value) return@launchEnrollment
            _enrollingPackages.update { it + packageName }
            try {
                val result = enrollmentService.leave(packageName)
                coroutineContext.ensureActive()
                publishOutcome(packageName, result, leaveOutcome(packageName, displayName(packageName)))
            } finally {
                _enrollingPackages.update { it - packageName }
            }
        }
    }

    /**
     * Rechecks one app after the user comes back from its page on Play, where they may have joined or
     * left. Shares the enrollment bookkeeping: the row shows as busy, and an expired session stops it.
     */
    fun recheckApp(packageName: String) {
        launchEnrollment {
            if (packageName in _enrollingPackages.value) return@launchEnrollment
            _enrollingPackages.update { it + packageName }
            try {
                if (betaRepository.recheck(packageName) == BetaStatus.ENROLLED) {
                    _messages.send(UiMessage.Resource(R.string.home_message_batch_enrolled, listOf(displayName(packageName))))
                }
            } catch (_: AuthenticationRequiredException) {
                authenticationRequired()
            } catch (_: BetaCheckUnavailableException) {
                _messages.send(UiMessage.Resource(R.string.home_error_check_failed))
            } finally {
                _enrollingPackages.update { it - packageName }
            }
        }
    }

    fun enrollAll(packages: List<String>) {
        launchEnrollment {
            // One batch at a time: a second would only compete with the first for the rate limit.
            if (!_enrollAllProgress.compareAndSet(null, RefreshProgress(checked = 0, total = packages.size))) return@launchEnrollment
            try {
                for ((index, packageName) in packages.withIndex()) {
                    if (packageName !in _enrollingPackages.value) {
                        if (!enrollInBatch(packageName)) return@launchEnrollment
                        // Derived from the service's own rate limit — never hardcode a second copy.
                        if (index < packages.lastIndex) delay(BetaEnrollmentService.MIN_ACTION_SPACING_MS)
                    }
                    _enrollAllProgress.value = RefreshProgress(checked = index + 1, total = packages.size)
                }
            } finally {
                _enrollAllProgress.value = null
            }
        }
    }

    /** Enrolls one app of a batch. Returns false when the session expired and the batch must stop. */
    private suspend fun enrollInBatch(packageName: String): Boolean {
        _enrollingPackages.update { it + packageName }
        try {
            val first = enrollmentService.enroll(packageName)
            currentCoroutineContext().ensureActive()
            val retried = first is EnrollmentResult.RateLimited
            val result = if (retried) {
                // Shouldn't happen given the inter-package spacing, but retry once as a safety net
                // against clock granularity.
                delay(BetaEnrollmentService.RATE_LIMIT_RETRY_BACKOFF_MS)
                enrollmentService.enroll(packageName).also { currentCoroutineContext().ensureActive() }
            } else {
                first
            }
            return publishOutcome(packageName, result, batchEnrollOutcome(displayName(packageName), retried))
        } finally {
            _enrollingPackages.update { it - packageName }
        }
    }

    /**
     * Publishes one enroll/leave outcome. A verified status is persisted at once and the Room flow
     * updates the row from it, so a success needs no rescan: one used to follow every action, and
     * swapped the list for a loader each time. Returns false when the session has expired — Home
     * is then on its way to login, and a batch must stop rather than spend its remaining packages
     * on requests that cannot succeed.
     */
    private suspend fun publishOutcome(packageName: String, result: EnrollmentResult, outcome: OutcomeSpec): Boolean {
        when (result) {
            is EnrollmentResult.Success -> {
                betaRepository.recordEnrollmentStatus(packageName, result.status)
                // The history screen lists the betas joined from inside the app, and that has to
                // include the ones the user joined (or left) by hand, not only auto-enroll's.
                enrollmentHistoryStore.record(packageName, displayName(packageName), outcome.historyStatus, EnrollmentSource.MANUAL)
                _messages.send(outcome.success(result.status))
                // Anonymous by design, like every event here; see hideApp.
                analyticsManager.capture(outcome.analyticsEvent)
            }

            is EnrollmentResult.Error -> _messages.send(outcome.error(result.message))

            is EnrollmentResult.RateLimited -> _messages.send(outcome.rateLimited)

            is EnrollmentResult.NoCookies -> {
                authenticationRequired()
                return false
            }
        }
        return true
    }

    /**
     * A first [HomeUiState.Success] for [apps]. Search and filters come from [savedStateHandle],
     * which outlives process death; sort and view mode come from preferences.
     */
    private fun restoredSuccess(apps: List<AppWithBeta>) = HomeUiState.Success(
        apps = apps,
        searchQuery = savedStateHandle.get<String>(KEY_SEARCH_QUERY) ?: "",
        selectedStatuses = savedStateHandle.get<Array<String>>(KEY_SELECTED_STATUSES)
            ?.mapNotNull { name -> BetaStatus.entries.firstOrNull { it.name == name } }
            ?.toSet()
            .orEmpty(),
        sortOption = initialSortOption,
        viewMode = initialViewMode,
    )

    /** The label the user knows an app by, falling back to the package for one Home does not list. */
    private fun displayName(packageName: String): String {
        val apps = (_uiState.value as? HomeUiState.Success)?.apps.orEmpty()
        return apps.firstOrNull { it.packageName == packageName }?.appName ?: packageName
    }

    private fun launchEnrollment(block: suspend CoroutineScope.() -> Unit) {
        viewModelScope.launch {
            if (_uiState.value is HomeUiState.NeedAuth) return@launch
            val job = coroutineContext.job
            enrollmentJobs.add(job)
            try {
                block()
            } finally {
                enrollmentJobs.remove(job)
            }
        }
    }

    private suspend fun authenticationRequired() {
        val currentJob = currentCoroutineContext().job
        refreshJob?.takeUnless { it === currentJob }?.cancel()
        enrollmentJobs.toList().filterNot { it === currentJob }.forEach { it.cancel() }
        _refreshProgress.value = null
        _uiState.value = HomeUiState.NeedAuth
        _messages.send(UiMessage.Resource(R.string.home_message_auth_required))
    }

    private companion object {
        const val KEY_SEARCH_QUERY = "searchQuery"
        const val KEY_SELECTED_STATUSES = "selectedStatuses"
    }
}

/**
 * What differs between Home's enroll and leave paths when they publish an outcome. Persisting the
 * verified status and routing an expired session to login are shared, so they cannot drift.
 */
private class OutcomeSpec(
    val analyticsEvent: String,
    val historyStatus: EnrollmentStatus,
    val success: (BetaStatus) -> UiMessage,
    val error: (String) -> UiMessage,
    val rateLimited: UiMessage,
)

// Messages name the app: the list is sorted by status, so a changed row moves away from where the
// user tapped and the next app takes its place, which reads as "nothing happened".
private fun singleEnrollOutcome(packageName: String, appName: String) = OutcomeSpec(
    analyticsEvent = "beta_enrolled",
    historyStatus = EnrollmentStatus.ENROLLED,
    success = { UiMessage.Resource(R.string.home_message_batch_enrolled, listOf(appName)) },
    error = { actionFailed(packageName, appName, it) },
    rateLimited = UiMessage.Resource(R.string.home_message_rate_limited),
)

private fun leaveOutcome(packageName: String, appName: String) = OutcomeSpec(
    analyticsEvent = "beta_left",
    historyStatus = EnrollmentStatus.LEFT,
    success = { status ->
        val message = when (status) {
            BetaStatus.OPEN -> R.string.home_message_left_open
            BetaStatus.FULL -> R.string.home_message_left_full
            else -> R.string.home_message_left
        }
        UiMessage.Resource(message, listOf(appName))
    },
    error = { actionFailed(packageName, appName, it) },
    rateLimited = UiMessage.Resource(R.string.home_message_rate_limited),
)

private fun actionFailed(packageName: String, appName: String, reason: String) =
    UiMessage.WithPlayPage(UiMessage.Resource(R.string.home_message_batch_error, listOf(appName, reason)), packageName)

/** A batch names each app, and a failed retry reports only that it failed. */
private fun batchEnrollOutcome(appName: String, retried: Boolean) = OutcomeSpec(
    analyticsEvent = "beta_enrolled",
    historyStatus = EnrollmentStatus.ENROLLED,
    success = { UiMessage.Resource(R.string.home_message_batch_enrolled, listOf(appName)) },
    error = { message ->
        if (retried) {
            UiMessage.Resource(R.string.home_message_batch_retry_failed, listOf(appName))
        } else {
            UiMessage.Resource(R.string.home_message_batch_error, listOf(appName, message))
        }
    },
    rateLimited = UiMessage.Resource(R.string.home_message_batch_retry_failed, listOf(appName)),
)

private fun BetaStatusEntity.toAppWithBeta(isWatched: Boolean) = AppWithBeta(
    packageName = packageName,
    appName = appName,
    status = status.toBetaStatusOrUnknown(),
    checkedAt = checkedAt,
    currentVersion = currentVersion,
    isWatched = isWatched,
)

/**
 * Text for the user, carried as a string resource so the ViewModel holds no English and the
 * screen resolves it in the current locale. [Plain] is for text that arrives already worded, such
 * as an enrollment error relayed from the service.
 */
sealed interface UiMessage {
    data class Resource(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiMessage
    data class Plain(val text: String) : UiMessage

    /**
     * A failed in-app action on one app, shown with a button that opens its Play page. In-app
     * enrollment depends on a page Google can change at any time, so a failure always leaves the
     * user a way to finish by hand.
     */
    data class WithPlayPage(val message: UiMessage, val packageName: String) : UiMessage
}
