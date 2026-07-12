package com.betamuncher.app.ui.screen.home

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.ui.component.ProUpgradeDialog

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToWishlist: () -> Unit,
    onNavigateToChangelog: (packageName: String, appName: String) -> Unit,
    onNeedReauth: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isProBuild = viewModel.isProBuild
    val isPremium by viewModel.isPremium.collectAsStateWithLifecycle()
    val subscriptionPriceLabel by viewModel.subscriptionPriceLabel.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    var showUpgradeDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Fix 15: Read from ViewModel instead of directly from DataStore
    val inAppEnrollmentEnabled by viewModel.inAppEnrollmentEnabled.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()

    // Request notification permission once when notifications are enabled but not yet granted (API 33+).
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Preference stays enabled; Settings toggle handles explicit opt-out. */ }
    var hasRequestedNotificationPermission by remember { mutableStateOf(false) }

    LaunchedEffect(notificationsEnabled) {
        if (notificationsEnabled &&
            !hasRequestedNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            hasRequestedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Enrollment loading states
    val enrollingPackages by viewModel.enrollingPackages.collectAsStateWithLifecycle()

    // Handle enrollment events via Snackbar
    LaunchedEffect(Unit) {
        viewModel.enrollmentEvents.collect { event ->
            when (event) {
                is EnrollmentEvent.Success -> snackbarHostState.showSnackbar(event.message)
                is EnrollmentEvent.Error -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.billingMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    if (showUpgradeDialog) {
        ProUpgradeDialog(
            onDismiss = { showUpgradeDialog = false },
            onSubscribe = {
                showUpgradeDialog = false
                (context as? Activity)?.let { viewModel.launchUpgrade(it) }
            },
            priceLabel = subscriptionPriceLabel,
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            HomeTopBar(
                scrollBehavior = scrollBehavior,
                onRefresh = { viewModel.refresh() },
                onSettings = onNavigateToSettings,
                onWishlist = {
                    if (isPremium) onNavigateToWishlist()
                    else showUpgradeDialog = true
                },
                showWishlist = isProBuild,
                sortOption = (uiState as? HomeUiState.Success)?.sortOption,
                onSortChanged = { viewModel.setSortOption(it) },
                viewMode = (uiState as? HomeUiState.Success)?.viewMode,
                onViewModeChanged = { viewModel.toggleViewMode() },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when (val state = uiState) {
            is HomeUiState.Loading -> LoadingContent(
                progress = state.progress,
                checked = state.checked,
                total = state.total,
                modifier = Modifier.padding(padding),
            )
            is HomeUiState.Success -> {
                if (state.apps.isEmpty()) {
                    EmptyContent(modifier = Modifier.padding(padding))
                } else {
                    SuccessContent(
                        state = state,
                        viewModel = viewModel,
                        onNavigateToChangelog = onNavigateToChangelog,
                        inAppEnrollmentEnabled = inAppEnrollmentEnabled,
                        isProBuild = isProBuild,
                        isSubscribed = isPremium,
                        onRequestUpgrade = { showUpgradeDialog = true },
                        enrollingPackages = enrollingPackages,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
            is HomeUiState.NeedAuth -> {
                LaunchedEffect(Unit) { onNeedReauth() }
                LoadingContent(
                    progress = 0f,
                    checked = 0,
                    total = 0,
                    modifier = Modifier.padding(padding),
                )
            }
            is HomeUiState.Error -> ErrorContent(
                message = state.message,
                onRetry = { viewModel.refresh() },
                modifier = Modifier.padding(padding),
            )
        }
    }
}
