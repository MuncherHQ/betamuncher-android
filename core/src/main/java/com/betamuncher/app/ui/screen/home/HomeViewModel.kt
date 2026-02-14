package com.betamuncher.app.ui.screen.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.model.SortOption
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.data.remote.EnrollmentResult
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.premium.PremiumFeatures
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ViewMode { LIST, GRID }

sealed interface HomeUiState {
    data class Loading(
        val progress: Float = 0f,
        val checked: Int = 0,
        val total: Int = 0,
    ) : HomeUiState

    data class Success(
        val apps: List<AppWithBeta>,
        val searchQuery: String = "",
        val selectedStatuses: Set<BetaStatus> = emptySet(),
        val sortOption: SortOption = SortOption.STATUS,
        val viewMode: ViewMode = ViewMode.LIST,
    ) : HomeUiState {
        val filteredApps: List<AppWithBeta>
            get() {
                val filtered = apps.filter { app ->
                    val matchesSearch = searchQuery.isBlank() ||
                        app.appName.contains(searchQuery, ignoreCase = true) ||
                        app.packageName.contains(searchQuery, ignoreCase = true)
                    val matchesStatus = selectedStatuses.isEmpty() ||
                        app.status in selectedStatuses
                    matchesSearch && matchesStatus
                }
                return when (sortOption) {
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
    data class Error(val message: String) : HomeUiState
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    application: Application,
    private val betaRepository: BetaRepository,
    private val betaDao: BetaDao,
    private val cookieStore: CookieStore,
    private val syncScheduler: SyncScheduler,
    private val enrollmentService: BetaEnrollmentService,
    private val premiumFeatures: PremiumFeatures,
    private val analyticsManager: AnalyticsManager,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val isPremium: StateFlow<Boolean> = premiumFeatures.isPremium
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _enrollmentEvents = MutableSharedFlow<EnrollmentEvent>()
    val enrollmentEvents: SharedFlow<EnrollmentEvent> = _enrollmentEvents.asSharedFlow()

    /** Packages currently being enrolled/left */
    private val _enrollingPackages = MutableStateFlow<Set<String>>(emptySet())
    val enrollingPackages: StateFlow<Set<String>> = _enrollingPackages.asStateFlow()

    private var initialSortOption = SortOption.STATUS
    private var initialViewMode = ViewMode.LIST

    init {
        // Load saved preferences
        viewModelScope.launch {
            val prefs = getApplication<Application>().settingsDataStore.data.first()
            initialSortOption = prefs[PreferencesKeys.SORT_OPTION]?.let {
                try { SortOption.valueOf(it) } catch (_: Exception) { null }
            } ?: SortOption.STATUS
            initialViewMode = prefs[PreferencesKeys.VIEW_MODE]?.let {
                try { ViewMode.valueOf(it) } catch (_: Exception) { null }
            } ?: ViewMode.LIST
        }

        // Observe cached results from Room
        viewModelScope.launch {
            betaRepository.getAllBetaStatusFlow()
                .map { entities ->
                    entities.map { entity ->
                        AppWithBeta(
                            packageName = entity.packageName,
                            appName = entity.appName,
                            status = BetaStatus.valueOf(entity.status),
                            checkedAt = entity.checkedAt,
                            currentVersion = entity.currentVersion,
                        )
                    }
                }
                .collect { apps ->
                    if (apps.isNotEmpty()) {
                        val current = _uiState.value
                        _uiState.value = if (current is HomeUiState.Success) {
                            current.copy(apps = apps)
                        } else {
                            HomeUiState.Success(
                                apps = apps,
                                sortOption = initialSortOption,
                                viewMode = initialViewMode,
                            )
                        }
                    }
                }
        }

        // Trigger initial sync
        refresh()

        // Schedule periodic background checks
        syncScheduler.schedulePeriodicSync()
    }

    fun refresh() {
        if (!cookieStore.hasCookies()) {
            _uiState.value = HomeUiState.NeedAuth
            return
        }

        viewModelScope.launch {
            _uiState.value = HomeUiState.Loading()
            try {
                betaRepository.syncAll { checked, total ->
                    _uiState.value = HomeUiState.Loading(
                        progress = checked.toFloat() / total,
                        checked = checked,
                        total = total,
                    )
                }
                // When all results were cached, Room Flow won't emit (no DB write happened).
                // Explicitly transition to Success by reading current DB state.
                if (_uiState.value is HomeUiState.Loading) {
                    val apps = betaRepository.getAllBetaStatuses().map { entity ->
                        AppWithBeta(
                            packageName = entity.packageName,
                            appName = entity.appName,
                            status = BetaStatus.valueOf(entity.status),
                            checkedAt = entity.checkedAt,
                            currentVersion = entity.currentVersion,
                        )
                    }
                    _uiState.value = HomeUiState.Success(
                        apps = apps,
                        sortOption = initialSortOption,
                        viewMode = initialViewMode,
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
            } catch (e: Exception) {
                _uiState.value = HomeUiState.Error(
                    message = e.message ?: "Failed to check betas",
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            _uiState.value = current.copy(searchQuery = query)
        }
    }

    fun toggleStatusFilter(status: BetaStatus) {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            val newSet = if (status in current.selectedStatuses) {
                current.selectedStatuses - status
            } else {
                current.selectedStatuses + status
            }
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
            getApplication<Application>().settingsDataStore.updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    set(PreferencesKeys.SORT_OPTION, option.name)
                }
            }
        }
    }

    fun toggleViewMode() {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            val newMode = if (current.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
            initialViewMode = newMode
            _uiState.value = current.copy(viewMode = newMode)
            viewModelScope.launch {
                getApplication<Application>().settingsDataStore.updateData { prefs ->
                    prefs.toMutablePreferences().apply {
                        set(PreferencesKeys.VIEW_MODE, newMode.name)
                    }
                }
            }
        }
    }

    fun hideApp(packageName: String) {
        viewModelScope.launch {
            betaDao.setHidden(packageName, true)
            analyticsManager.capture("app_hidden", mapOf("package" to packageName))
        }
    }

    fun enrollInApp(packageName: String) {
        viewModelScope.launch {
            _enrollingPackages.value += packageName
            when (val result = enrollmentService.enroll(packageName)) {
                is EnrollmentResult.Success -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Success("Enrolled in beta"))
                    analyticsManager.capture("beta_enrolled", mapOf("package" to packageName))
                    // Refresh status after a short delay
                    delay(2000)
                    refresh()
                }
                is EnrollmentResult.Error -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Error(result.message))
                }
                is EnrollmentResult.RateLimited -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Error("Please wait a few seconds between actions"))
                }
                is EnrollmentResult.NoCookies -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Error("Authentication required"))
                }
            }
            _enrollingPackages.value -= packageName
        }
    }

    fun leaveApp(packageName: String) {
        viewModelScope.launch {
            _enrollingPackages.value += packageName
            when (val result = enrollmentService.leave(packageName)) {
                is EnrollmentResult.Success -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Success("Left beta program"))
                    analyticsManager.capture("beta_left", mapOf("package" to packageName))
                    delay(2000)
                    refresh()
                }
                is EnrollmentResult.Error -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Error(result.message))
                }
                is EnrollmentResult.RateLimited -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Error("Please wait a few seconds between actions"))
                }
                is EnrollmentResult.NoCookies -> {
                    _enrollmentEvents.emit(EnrollmentEvent.Error("Authentication required"))
                }
            }
            _enrollingPackages.value -= packageName
        }
    }
}

sealed interface EnrollmentEvent {
    data class Success(val message: String) : EnrollmentEvent
    data class Error(val message: String) : EnrollmentEvent
}
