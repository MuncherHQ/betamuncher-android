package com.betamuncher.app.ui.screen.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.data.model.SortOption
import com.betamuncher.app.ui.component.AppBetaCard
import com.betamuncher.app.ui.component.AppBetaGridItem
import com.betamuncher.app.ui.component.ProUpgradeDialog
import com.betamuncher.core.R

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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SuccessContent(
    state: HomeUiState.Success,
    viewModel: HomeViewModel,
    onNavigateToChangelog: (packageName: String, appName: String) -> Unit,
    inAppEnrollmentEnabled: Boolean,
    isProBuild: Boolean,
    isSubscribed: Boolean,
    onRequestUpgrade: () -> Unit,
    enrollingPackages: Set<String>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val filteredApps = state.filteredApps
    val openBetas = filteredApps.filter { it.status == BetaStatus.OPEN }

    // Confirmation dialog state
    var confirmAction by remember { mutableStateOf<ConfirmAction?>(null) }

    confirmAction?.let { action ->
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text(action.title) },
            text = { Text(action.message) },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        action.onConfirm()
                        confirmAction = null
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(action.confirmLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Search bar
        TextField(
            value = state.searchQuery,
            onValueChange = { viewModel.updateSearchQuery(it) },
            placeholder = { Text(stringResource(R.string.home_search_placeholder)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.home_search_clear))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        // Filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(BetaStatus.entries.toList()) { status ->
                val selected = status in state.selectedStatuses
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.toggleStatusFilter(status) },
                    label = { Text(status.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    shape = RoundedCornerShape(50),
                )
            }
        }

        // Result count
        Text(
            text = stringResource(R.string.home_apps_count, filteredApps.size, state.apps.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        when (state.viewMode) {
            ViewMode.LIST -> {
                // App list
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (openBetas.isNotEmpty()) {
                        item(key = "enroll_all") {
                            Button(
                                onClick = {
                                    when {
                                        isProBuild && isSubscribed -> {
                                            viewModel.enrollAll(openBetas.map { it.packageName })
                                        }
                                        isProBuild && !isSubscribed -> {
                                            onRequestUpgrade()
                                        }
                                        inAppEnrollmentEnabled -> {
                                            viewModel.enrollAll(openBetas.map { it.packageName })
                                        }
                                        else -> {
                                            for (app in openBetas) {
                                                openBetaEnrollment(context, app.packageName)
                                            }
                                        }
                                    }
                                },
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.home_enroll_all_count, openBetas.size))
                            }
                        }
                    }
                    items(filteredApps, key = { it.packageName }) { app ->
                        val enrollTitle = stringResource(R.string.home_enroll_confirm_title)
                        val enrollMessage = stringResource(R.string.home_enroll_confirm_message, app.appName)
                        val enrollLabel = stringResource(R.string.action_enroll)
                        val leaveTitle = stringResource(R.string.home_leave_confirm_title)
                        val leaveMessage = stringResource(R.string.home_leave_confirm_message, app.appName)
                        val leaveLabel = stringResource(R.string.action_leave)
                        AppBetaCard(
                            app = app,
                            onEnroll = if (app.status == BetaStatus.OPEN) {
                                if (inAppEnrollmentEnabled) {
                                    {
                                        confirmAction = ConfirmAction(
                                            title = enrollTitle,
                                            message = enrollMessage,
                                            confirmLabel = enrollLabel,
                                            onConfirm = { viewModel.enrollInApp(app.packageName) },
                                        )
                                    }
                                } else {
                                    { openBetaEnrollment(context, app.packageName) }
                                }
                            } else {
                                null
                            },
                            onLeave = if (app.status == BetaStatus.ENROLLED && inAppEnrollmentEnabled) {
                                {
                                    confirmAction = ConfirmAction(
                                        title = leaveTitle,
                                        message = leaveMessage,
                                        confirmLabel = leaveLabel,
                                        onConfirm = { viewModel.leaveApp(app.packageName) },
                                    )
                                }
                            } else {
                                null
                            },
                            onHide = { viewModel.hideApp(app.packageName) },
                            onViewChangelog = if (app.currentVersion != null) {
                                { onNavigateToChangelog(app.packageName, app.appName) }
                            } else {
                                null
                            },
                            isEnrolling = app.packageName in enrollingPackages,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            ViewMode.GRID -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        AppBetaGridItem(
                            app = app,
                            onEnroll = if (app.status == BetaStatus.OPEN) {
                                if (inAppEnrollmentEnabled) {
                                    { viewModel.enrollInApp(app.packageName) }
                                } else {
                                    { openBetaEnrollment(context, app.packageName) }
                                }
                            } else null,
                            onLeave = if (app.status == BetaStatus.ENROLLED && inAppEnrollmentEnabled) {
                                { viewModel.leaveApp(app.packageName) }
                            } else null,
                            onHide = { viewModel.hideApp(app.packageName) },
                            onViewChangelog = if (app.currentVersion != null) {
                                { onNavigateToChangelog(app.packageName, app.appName) }
                            } else null,
                            isEnrolling = app.packageName in enrollingPackages,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

private data class ConfirmAction(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val onConfirm: () -> Unit,
)

private fun openBetaEnrollment(context: Context, packageName: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/apps/testing/$packageName"))
    context.startActivity(intent)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeTopBar(
    scrollBehavior: TopAppBarScrollBehavior,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onWishlist: () -> Unit,
    showWishlist: Boolean,
    sortOption: SortOption?,
    onSortChanged: (SortOption) -> Unit,
    viewMode: ViewMode?,
    onViewModeChanged: () -> Unit,
) {
    var showSortMenu by remember { mutableStateOf(false) }

    LargeTopAppBar(
        title = { Text(stringResource(R.string.home_title)) },
        actions = {
            // View mode toggle
            if (viewMode != null) {
                IconButton(onClick = onViewModeChanged) {
                    Icon(
                        if (viewMode == ViewMode.LIST) Icons.Outlined.GridView
                        else Icons.Outlined.ViewList,
                        contentDescription = stringResource(R.string.home_toggle_view),
                    )
                }
            }
            // Sort
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.Outlined.Sort, contentDescription = stringResource(R.string.home_sort))
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                ) {
                    SortOption.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.displayName) },
                            onClick = {
                                onSortChanged(option)
                                showSortMenu = false
                            },
                            leadingIcon = if (sortOption == option) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
            // Wishlist (Pro builds only)
            if (showWishlist) {
                IconButton(onClick = onWishlist) {
                    Icon(Icons.Outlined.Bookmarks, contentDescription = stringResource(R.string.home_wishlist))
                }
            }
            // Refresh
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.home_refresh))
            }
            // Settings
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.home_settings))
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingContent(
    progress: Float,
    checked: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "progress",
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 48.dp),
        ) {
            if (total > 0) {
                Text(
                    text = stringResource(R.string.home_loading_checking),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.home_loading_apps_count, checked, total),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(24.dp))
                LinearWavyProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth(),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            } else {
                Text(
                    text = stringResource(R.string.home_loading_preparing),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(24.dp))
                LoadingIndicator(
                    modifier = Modifier.size(48.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun EmptyContent(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 48.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Inventory2,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.home_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.home_empty_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 48.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLargeIncreased,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.home_error_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            FilledTonalButton(
                onClick = onRetry,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.action_retry))
            }
        }
    }
}
