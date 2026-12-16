package com.betamuncher.app.ui.screen.home

import android.content.res.Resources
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.ui.component.rememberBetaPageOpener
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
    val refreshProgress by viewModel.refreshProgress.collectAsStateWithLifecycle()
    val enrollAllProgress by viewModel.enrollAllProgress.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }

    // Fix 15: Read from ViewModel instead of directly from DataStore
    val inAppEnrollmentEnabled by viewModel.inAppEnrollmentEnabled.collectAsStateWithLifecycle()

    // Enrollment loading states
    val enrollingPackages by viewModel.enrollingPackages.collectAsStateWithLifecycle()

    // Messages arrive as resource ids and are worded here, in the current locale.
    val resources = LocalResources.current
    val openBetaPage by rememberUpdatedState(rememberBetaPageOpener(onReturn = viewModel::recheckApp))
    LaunchedEffect(resources) {
        viewModel.messages.collect { message ->
            val playPage = message as? UiMessage.WithPlayPage
            val result = snackbarHostState.showSnackbar(
                message = message.resolve(resources),
                actionLabel = playPage?.let { resources.getString(R.string.action_open_play_page) },
                duration = if (playPage == null) SnackbarDuration.Short else SnackbarDuration.Long,
            )
            if (playPage != null && result == SnackbarResult.ActionPerformed) openBetaPage(playPage.packageName)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            HomeTopBar(
                scrollBehavior = scrollBehavior,
                onRefresh = { viewModel.refresh() },
                onSettings = onNavigateToSettings,
                onWishlist = onNavigateToWishlist,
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
                progress = refreshProgress,
                modifier = Modifier.padding(padding),
            )

            is HomeUiState.Success -> Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                // A rescan reports progress here and leaves the list in place, so the user keeps
                // their scroll position while Room updates rows as the scan persists them.
                refreshProgress?.let { RefreshProgressBar(progress = it) }
                enrollAllProgress?.let { RefreshProgressBar(progress = it, label = R.string.home_enroll_all_progress) }
                if (state.apps.isEmpty()) {
                    EmptyContent(modifier = Modifier.weight(1f))
                } else {
                    SuccessContent(
                        state = state,
                        viewModel = viewModel,
                        onNavigateToChangelog = onNavigateToChangelog,
                        inAppEnrollmentEnabled = inAppEnrollmentEnabled,
                        enrollingPackages = enrollingPackages,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            is HomeUiState.NeedAuth -> {
                LaunchedEffect(Unit) { onNeedReauth() }
                LoadingContent(progress = null, modifier = Modifier.padding(padding))
            }

            is HomeUiState.Error -> ErrorContent(
                message = state.message.resolve(resources),
                onRetry = { viewModel.refresh() },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

// A message carries at most two arguments, so the spread's array copy costs nothing.
@Suppress("SpreadOperator")
private fun UiMessage.resolve(resources: Resources): String = when (this) {
    is UiMessage.Resource -> resources.getString(id, *args.toTypedArray())
    is UiMessage.Plain -> text
    is UiMessage.WithPlayPage -> message.resolve(resources)
}
