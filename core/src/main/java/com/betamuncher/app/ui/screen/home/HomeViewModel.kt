package com.betamuncher.app.ui.screen.home

import android.app.Activity
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.qualifiers.ApplicationContext
import com.betamuncher.app.data.local.PreferencesKeys
import com.betamuncher.app.data.local.dao.BetaDao
import com.betamuncher.app.data.local.settingsDataStore
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.model.toBetaStatusOrUnknown
import com.betamuncher.app.data.model.SortOption
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.BetaEnrollmentService
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.data.remote.EnrollmentResult
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.premium.PremiumFeatures
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    data class Error(val message: String) : HomeUiState
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val savedStateHandle: SavedStateHandle,
    private val betaRepository: BetaRepository,
    private val betaDao: BetaDao,
    private val cookieStore: CookieStore,
    private val syncScheduler: SyncScheduler,
    private val enrollmentService: BetaEnrollmentService,
    private val premiumFeatures: PremiumFeatures,
    private val analyticsManager: AnalyticsManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val isProBuild: Boolean = premiumFeatures.isProBuild

    val isPremium: StateFlow<Boolean> = premiumFeatures.isPremium
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val subscriptionPriceLabel: StateFlow<String?> = premiumFeatures.subscriptionPriceLabel
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val billingMessages = premiumFeatures.billingMessages
    private val _enrollmentEvents = Channel<EnrollmentEvent>(Channel.BUFFERED)
    val enrollmentEvents = _enrollmentEvents.receiveAsFlow()

    /** Packages currently being enrolled/left */
    private val _enrollingPackages = MutableStateFlow<Set<String>>(emptySet())
    val enrollingPackages: StateFlow<Set<String>> = _enrollingPackages.asStateFlow()

    // Fix 15: In-app enrollment preference exposed from ViewModel
    private val _inAppEnrollmentEnabled = MutableStateFlow(false)
    val inAppEnrollmentEnabled: StateFlow<Boolean> = _inAppEnrollmentEnabled.asStateFlow()

    private var initialSortOption = SortOption.STATUS
    private var initialViewMode = ViewMode.LIST

    init {
        // Restore saved search/filter state after process death
        val savedSearchQuery = savedStateHandle.get<String>("searchQuery") ?: ""
        val savedStatuses = savedStateHandle.get<Array<String>>("selectedStatuses")
            ?.mapNotNull { name -> try { BetaStatus.valueOf(name) } catch (_: Exception) { null } }
            ?.toSet() ?: emptySet()

        // Load preferences FIRST, then start Room observer — prevents race where
        // Room emits cached data before sort/view prefs are loaded.
        viewModelScope.launch {
            val prefs = context.settingsDataStore.data.first()
            initialSortOption = prefs[PreferencesKeys.SORT_OPTION]?.let {
                try { SortOption.valueOf(it) } catch (_: Exception) { null }
            } ?: SortOption.STATUS
            initialViewMode = prefs[PreferencesKeys.VIEW_MODE]?.let {
                try { ViewMode.valueOf(it) } catch (_: Exception) { null }
            } ?: ViewMode.LIST

            val intervalHours = prefs[PreferencesKeys.CHECK_INTERVAL_HOURS] ?: 12L
            syncScheduler.schedulePeriodicSync(intervalHours)

            // Now that prefs are loaded, start observing Room
            betaRepository.getAllBetaStatusFlow()
                .map { entities ->
                    entities.map { entity ->
                        AppWithBeta(
                            packageName = entity.packageName,
                            appName = entity.appName,
                            status = entity.status.toBetaStatusOrUnknown(),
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
                                searchQuery = savedSearchQuery,
                                selectedStatuses = savedStatuses,
                                sortOption = initialSortOption,
                                viewMode = initialViewMode,
                            )
                        }
                    }
                }
        }

        // Observe in-app enrollment preference
        viewModelScope.launch {
            context.settingsDataStore.data
                .map { it[PreferencesKeys.IN_APP_ENROLLMENT] ?: false }
                .collect { _inAppEnrollmentEnabled.value = it }
        }

        // Trigger initial sync
        refresh()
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
                            status = entity.status.toBetaStatusOrUnknown(),
                            checkedAt = entity.checkedAt,
                            currentVersion = entity.currentVersion,
                        )
                    }
                    // Preserve search/filter from SavedStateHandle if available
                    val restoredQuery = savedStateHandle.get<String>("searchQuery") ?: ""
                    val restoredStatuses = savedStateHandle.get<Array<String>>("selectedStatuses")
                        ?.mapNotNull { name -> try { BetaStatus.valueOf(name) } catch (_: Exception) { null } }
                        ?.toSet() ?: emptySet()
                    _uiState.value = HomeUiState.Success(
                        apps = apps,
                        searchQuery = restoredQuery,
                        selectedStatuses = restoredStatuses,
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
            } catch (_: AuthenticationRequiredException) {
                _uiState.value = HomeUiState.NeedAuth
            } catch (e: Exception) {
                _uiState.value = HomeUiState.Error(
                    message = e.message ?: "Failed to check betas",
                )
            }
        }
    }

    // Fix 18: Persist search query to SavedStateHandle
    fun updateSearchQuery(query: String) {
        val current = _uiState.value
        if (current is HomeUiState.Success) {
            savedStateHandle["searchQuery"] = query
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
            savedStateHandle["selectedStatuses"] = newSet.map { it.name }.toTypedArray()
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
            context.settingsDataStore.updateData { prefs ->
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
                context.settingsDataStore.updateData { prefs ->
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
            // Fix 16: Atomic update
            _enrollingPackages.update { it + packageName }
            when (val result = enrollmentService.enroll(packageName)) {
                is EnrollmentResult.Success -> {
                    _enrollmentEvents.send(EnrollmentEvent.Success("Enrolled in beta"))
                    analyticsManager.capture("beta_enrolled", mapOf("package" to packageName))
                    delay(2000)
                    refresh()
                }
                is EnrollmentResult.Error -> {
                    _enrollmentEvents.send(EnrollmentEvent.Error(result.message))
                }
                is EnrollmentResult.RateLimited -> {
                    _enrollmentEvents.send(EnrollmentEvent.Error("Please wait a few seconds between actions"))
                }
                is EnrollmentResult.NoCookies -> {
                    _enrollmentEvents.send(EnrollmentEvent.Error("Authentication required"))
                }
            }
            _enrollingPackages.update { it - packageName }
        }
    }

    fun leaveApp(packageName: String) {
        viewModelScope.launch {
            _enrollingPackages.update { it + packageName }
            when (val result = enrollmentService.leave(packageName)) {
                is EnrollmentResult.Success -> {
                    _enrollmentEvents.send(EnrollmentEvent.Success("Left beta program"))
                    analyticsManager.capture("beta_left", mapOf("package" to packageName))
                    delay(2000)
                    refresh()
                }
                is EnrollmentResult.Error -> {
                    _enrollmentEvents.send(EnrollmentEvent.Error(result.message))
                }
                is EnrollmentResult.RateLimited -> {
                    _enrollmentEvents.send(EnrollmentEvent.Error("Please wait a few seconds between actions"))
                }
                is EnrollmentResult.NoCookies -> {
                    _enrollmentEvents.send(EnrollmentEvent.Error("Authentication required"))
                }
            }
            _enrollingPackages.update { it - packageName }
        }
    }

    fun enrollAll(packages: List<String>) {
        viewModelScope.launch {
            if (isProBuild && !premiumFeatures.isPremium.first()) {
                _enrollmentEvents.send(
                    EnrollmentEvent.Error("BetaMuncher Pro subscription required for batch enrollment"),
                )
                return@launch
            }

            if (isProBuild) {
                for (packageName in packages) {
                    _enrollingPackages.update { it + packageName }
                }
                val results = premiumFeatures.batchEnroll(packages)
                results.forEach { (packageName, result) ->
                    result.fold(
                        onSuccess = {
                            _enrollmentEvents.send(EnrollmentEvent.Success("Enrolled in $packageName"))
                            analyticsManager.capture("beta_enrolled", mapOf("package" to packageName))
                        },
                        onFailure = { error ->
                            val message = error.message ?: "Enrollment failed"
                            _enrollmentEvents.send(EnrollmentEvent.Error("$packageName: $message"))
                        },
                    )
                    _enrollingPackages.update { it - packageName }
                }
                delay(2000)
                refresh()
                return@launch
            }

            for (packageName in packages) {
                _enrollingPackages.update { it + packageName }
                when (val result = enrollmentService.enroll(packageName)) {
                    is EnrollmentResult.Success -> {
                        _enrollmentEvents.send(EnrollmentEvent.Success("Enrolled in $packageName"))
                        analyticsManager.capture("beta_enrolled", mapOf("package" to packageName))
                    }
                    is EnrollmentResult.Error -> {
                        _enrollmentEvents.send(EnrollmentEvent.Error("$packageName: ${result.message}"))
                    }
                    is EnrollmentResult.RateLimited -> {
                        // Shouldn't happen with the 5.1s inter-package delay, but retry as safety net
                        delay(5_500)
                        when (val retry = enrollmentService.enroll(packageName)) {
                            is EnrollmentResult.Success -> {
                                _enrollmentEvents.send(EnrollmentEvent.Success("Enrolled in $packageName"))
                                analyticsManager.capture("beta_enrolled", mapOf("package" to packageName))
                            }
                            else -> {
                                _enrollmentEvents.send(EnrollmentEvent.Error("$packageName: retry failed"))
                            }
                        }
                    }
                    is EnrollmentResult.NoCookies -> {
                        _enrollmentEvents.send(EnrollmentEvent.Error("Authentication required"))
                        _enrollingPackages.update { it - packageName }
                        return@launch
                    }
                }
                _enrollingPackages.update { it - packageName }
                // 5.1s clears the service's 5s rate-limit window, avoiding redundant retries
                delay(5_100L)
            }
            delay(2000)
            refresh()
        }
    }

    fun launchUpgrade(activity: Activity) {
        viewModelScope.launch {
            premiumFeatures.launchPurchaseFlow(activity)
        }
    }
}

sealed interface EnrollmentEvent {
    data class Success(val message: String) : EnrollmentEvent
    data class Error(val message: String) : EnrollmentEvent
}
