package com.betamuncher.app.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.ui.component.AppBetaCard
import com.betamuncher.app.ui.component.AppBetaGridItem
import com.betamuncher.app.ui.component.CardList
import com.betamuncher.app.ui.component.labelRes
import com.betamuncher.app.ui.component.rememberBetaPageOpener
import com.betamuncher.core.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SuccessContent(
    state: HomeUiState.Success,
    viewModel: HomeViewModel,
    onNavigateToChangelog: (packageName: String, appName: String) -> Unit,
    inAppEnrollmentEnabled: Boolean,
    enrollingPackages: Set<String>,
    modifier: Modifier = Modifier,
) {
    val filteredApps = state.filteredApps
    val openBetaPage = rememberBetaPageOpener(onReturn = viewModel::recheckApp)

    // Batch enrollment is an in-app action only. Without in-app enrollment each row already links
    // to its own Play page, and a batch could only open one Play page per open beta, all at once.
    // While a batch runs, the progress bar above the list replaces the button.
    val enrollAllProgress by viewModel.enrollAllProgress.collectAsStateWithLifecycle()
    val enrollAllPackages = if (inAppEnrollmentEnabled && enrollAllProgress == null) {
        filteredApps.filter { it.status == BetaStatus.OPEN }.map { it.packageName }
    } else {
        emptyList()
    }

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
                    label = { Text(stringResource(status.labelRes())) },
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
                CardList {
                    if (enrollAllPackages.isNotEmpty()) {
                        item(key = ENROLL_ALL_KEY) {
                            EnrollAllButton(count = enrollAllPackages.size, onClick = { viewModel.enrollAll(enrollAllPackages) })
                        }
                    }
                    items(filteredApps, key = { it.packageName }) { app ->
                        val actions = appActions(
                            app = app,
                            inAppEnrollmentEnabled = inAppEnrollmentEnabled,
                            viewModel = viewModel,
                            onOpenBetaPage = { openBetaPage(app.packageName) },
                            onNavigateToChangelog = onNavigateToChangelog,
                            onConfirm = { confirmAction = it },
                        )
                        AppBetaCard(
                            app = app,
                            onOpenBetaPage = { openBetaPage(app.packageName) },
                            onEnroll = actions.onEnroll,
                            onLeave = actions.onLeave,
                            onHide = { viewModel.hideApp(app.packageName) },
                            onViewChangelog = actions.onViewChangelog,
                            onToggleWatch = actions.onToggleWatch,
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
                    // Spans the full row, so grid users get the same batch action as list users.
                    if (enrollAllPackages.isNotEmpty()) {
                        item(key = ENROLL_ALL_KEY, span = { GridItemSpan(maxLineSpan) }) {
                            EnrollAllButton(count = enrollAllPackages.size, onClick = { viewModel.enrollAll(enrollAllPackages) })
                        }
                    }
                    items(filteredApps, key = { it.packageName }) { app ->
                        val actions = appActions(
                            app = app,
                            inAppEnrollmentEnabled = inAppEnrollmentEnabled,
                            viewModel = viewModel,
                            onOpenBetaPage = { openBetaPage(app.packageName) },
                            onNavigateToChangelog = onNavigateToChangelog,
                            onConfirm = { confirmAction = it },
                        )
                        AppBetaGridItem(
                            app = app,
                            onEnroll = actions.onEnroll,
                            onLeave = actions.onLeave,
                            onHide = { viewModel.hideApp(app.packageName) },
                            onViewChangelog = actions.onViewChangelog,
                            onToggleWatch = actions.onToggleWatch,
                            isEnrolling = app.packageName in enrollingPackages,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** Never a package name, which always contains a dot, so it cannot collide with a row's key. */
private const val ENROLL_ALL_KEY = "enroll_all"

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EnrollAllButton(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.home_enroll_all_count, count))
    }
}

private data class ConfirmAction(val title: String, val message: String, val confirmLabel: String, val onConfirm: () -> Unit)

/** The optional row actions, each null when it does not apply to the app's current status. */
private data class AppActions(
    val onEnroll: (() -> Unit)?,
    val onLeave: (() -> Unit)?,
    val onViewChangelog: (() -> Unit)?,
    val onToggleWatch: (() -> Unit)?,
)

/**
 * Builds the enroll / leave / changelog / watch callbacks for one app.
 *
 * Shared by both view modes so the two cannot drift. They previously had: list mode routed in-app
 * enroll and leave through a confirmation dialog while grid mode called the ViewModel directly, so
 * whether joining or leaving a beta asked first depended on which view the user happened to be in.
 * Leaving is the one that stings — it drops the user from the programme and can cost them the beta
 * build — and in grid mode it was reachable as a long-press followed by a single menu tap.
 *
 * Only the in-app path needs confirming. With in-app enrollment off, both actions open the Play
 * page, which asks for its own confirmation before changing anything.
 */
@Composable
private fun appActions(
    app: AppWithBeta,
    inAppEnrollmentEnabled: Boolean,
    viewModel: HomeViewModel,
    onOpenBetaPage: () -> Unit,
    onNavigateToChangelog: (packageName: String, appName: String) -> Unit,
    onConfirm: (ConfirmAction) -> Unit,
): AppActions {
    val enrollTitle = stringResource(R.string.home_enroll_confirm_title)
    val enrollMessage = stringResource(R.string.home_enroll_confirm_message, app.appName)
    val enrollLabel = stringResource(R.string.action_enroll)
    val leaveTitle = stringResource(R.string.home_leave_confirm_title)
    val leaveMessage = stringResource(R.string.home_leave_confirm_message, app.appName)
    val leaveLabel = stringResource(R.string.action_leave)

    return AppActions(
        onEnroll = when {
            app.status != BetaStatus.OPEN -> null

            !inAppEnrollmentEnabled -> onOpenBetaPage

            else -> {
                {
                    onConfirm(
                        ConfirmAction(
                            title = enrollTitle,
                            message = enrollMessage,
                            confirmLabel = enrollLabel,
                            onConfirm = { viewModel.enrollInApp(app.packageName) },
                        ),
                    )
                }
            }
        },
        onLeave = when {
            app.status != BetaStatus.ENROLLED -> null

            !inAppEnrollmentEnabled -> onOpenBetaPage

            else -> {
                {
                    onConfirm(
                        ConfirmAction(
                            title = leaveTitle,
                            message = leaveMessage,
                            confirmLabel = leaveLabel,
                            onConfirm = { viewModel.leaveApp(app.packageName) },
                        ),
                    )
                }
            }
        },
        onViewChangelog = if (app.currentVersion != null) {
            { onNavigateToChangelog(app.packageName, app.appName) }
        } else {
            null
        },
        // An app on the Watchlist keeps the action in every status, so it can always be taken off.
        onToggleWatch = if (app.status == BetaStatus.FULL || app.isWatched) {
            { viewModel.setWatched(app.packageName, !app.isWatched) }
        } else {
            null
        },
    )
}
