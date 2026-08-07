package com.betamuncher.app.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.ui.component.AppBetaCard
import com.betamuncher.app.ui.component.AppBetaGridItem
import com.betamuncher.app.ui.component.CardList
import com.betamuncher.app.util.openBetaEnrollment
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
                CardList {
                    if (openBetas.isNotEmpty()) {
                        item(key = "enroll_all") {
                            Button(
                                onClick = {
                                    if (inAppEnrollmentEnabled) {
                                        viewModel.enrollAll(openBetas.map { it.packageName })
                                    } else {
                                        for (app in openBetas) {
                                            context.openBetaEnrollment(app.packageName)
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
                                    { context.openBetaEnrollment(app.packageName) }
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
                        val enrollTitle = stringResource(R.string.home_enroll_confirm_title)
                        val enrollMessage = stringResource(R.string.home_enroll_confirm_message, app.appName)
                        val enrollLabel = stringResource(R.string.action_enroll)
                        val leaveTitle = stringResource(R.string.home_leave_confirm_title)
                        val leaveMessage = stringResource(R.string.home_leave_confirm_message, app.appName)
                        val leaveLabel = stringResource(R.string.action_leave)
                        AppBetaGridItem(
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
                                    { context.openBetaEnrollment(app.packageName) }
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
        }
    }
}

private data class ConfirmAction(val title: String, val message: String, val confirmLabel: String, val onConfirm: () -> Unit)
