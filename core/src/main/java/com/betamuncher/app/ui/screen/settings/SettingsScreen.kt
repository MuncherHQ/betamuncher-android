package com.betamuncher.app.ui.screen.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.donation.DonationLink
import com.betamuncher.core.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onNavigateToHiddenApps: () -> Unit,
    onNavigateToEnrollmentHistory: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val donationTiers by viewModel.donationTiers.collectAsStateWithLifecycle()
    // Not collected: fixed for the lifetime of the build, so there is nothing to observe.
    val externalLinks = viewModel.externalLinks
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.donationMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Raised when crowdsourcing is switched off and there is something already shared to remove.
    // Crowdsourcing is already off by the time this shows — the only question is the past data.
    val showDeleteSharedDataPrompt by viewModel.showDeleteSharedDataPrompt
        .collectAsStateWithLifecycle()
    if (showDeleteSharedDataPrompt) {
        val deletionScheduledMessage = stringResource(R.string.crowdsource_delete_scheduled)
        AlertDialog(
            // Dismissing (back press / outside tap) means "keep" — never destroy data by default.
            onDismissRequest = { viewModel.dismissDeleteSharedDataPrompt() },
            icon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
            title = { Text(stringResource(R.string.crowdsource_delete_dialog_title)) },
            text = { Text(stringResource(R.string.crowdsource_delete_dialog_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.confirmDeleteSharedData()
                        scope.launch { snackbarHostState.showSnackbar(deletionScheduledMessage) }
                    },
                ) {
                    Text(stringResource(R.string.crowdsource_delete_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissDeleteSharedDataPrompt() }) {
                    Text(stringResource(R.string.crowdsource_delete_dialog_keep))
                }
            },
        )
    }

    // Request notification permission when the user enables notifications
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.setNotificationsEnabled(granted)
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            // Notifications toggle
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_notifications_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.settings_notifications_summary))
                },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = state.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.setNotificationsEnabled(enabled)
                            }
                        },
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            // Check interval
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_check_interval_title))
                },
                supportingContent = {
                    Column {
                        Text(stringResource(R.string.settings_check_interval_summary))
                        Spacer(modifier = Modifier.height(12.dp))
                        Row {
                            listOf(1L, 3L, 6L, 12L, 24L).forEach { hours ->
                                val selected = state.checkIntervalHours == hours
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setCheckInterval(hours) },
                                    label = { Text(stringResource(R.string.settings_check_interval_hours, hours)) },
                                    shape = RoundedCornerShape(50),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    ),
                                )
                                if (hours != 24L) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                            }
                        }
                    }
                },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            // Crowdsource toggle
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_crowdsource_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.settings_crowdsource_summary))
                },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = state.crowdsourceEnabled,
                        onCheckedChange = { viewModel.setCrowdsourceEnabled(it) },
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            // Hidden apps
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_hidden_apps_title)) },
                supportingContent = { Text(stringResource(R.string.settings_hidden_apps_summary)) },
                leadingContent = {
                    Icon(
                        Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier = Modifier.clickable { onNavigateToHiddenApps() },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            // In-app enrollment (experimental). Governs whether "Enroll all" uses the in-app
            // path or opens each Play page in the browser.
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_in_app_enrollment_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.settings_in_app_enrollment_summary))
                },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = state.inAppEnrollmentEnabled,
                        onCheckedChange = { viewModel.setInAppEnrollmentEnabled(it) },
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_enroll_title)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_enroll_summary)) },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = state.autoEnrollEnabled,
                        onCheckedChange = { viewModel.setAutoEnrollEnabled(it) },
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_enrollment_history_title)) },
                supportingContent = { Text(stringResource(R.string.settings_enrollment_history_summary)) },
                leadingContent = {
                    Icon(
                        Icons.Outlined.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier = Modifier.clickable { onNavigateToEnrollmentHistory() },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            // Support — BetaMuncher has no paid tier. What this section can offer depends on the
            // distribution channel, not on anything the user has bought: F-Droid gets the external
            // funding links, the Play build gets the in-app tip jar and no links at all, because
            // Play's Payments policy exempts only tax-exempt donations (ADR-0014). Both lists can be
            // empty — an unconfigured Play build has no tiers yet and no links either — in which
            // case the whole section including its header is omitted rather than left as a
            // dead-end. See ADR-0012 for why there is no tier to gate on.
            if (externalLinks.isNotEmpty() || donationTiers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_support_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )

                externalLinks.forEach { link ->
                    // Labels and icons are chosen here, not carried on DonationLink: presentation
                    // belongs to the composable so the strings stay translatable in res/.
                    val titleRes = when (link.kind) {
                        DonationLink.Kind.GITHUB_SPONSORS -> R.string.settings_sponsor_title
                        DonationLink.Kind.KO_FI -> R.string.settings_kofi_title
                    }
                    val summaryRes = when (link.kind) {
                        DonationLink.Kind.GITHUB_SPONSORS -> R.string.settings_sponsor_summary
                        DonationLink.Kind.KO_FI -> R.string.settings_kofi_summary
                    }
                    val icon = when (link.kind) {
                        DonationLink.Kind.GITHUB_SPONSORS -> Icons.Outlined.Favorite
                        DonationLink.Kind.KO_FI -> Icons.Outlined.Coffee
                    }

                    ListItem(
                        headlineContent = { Text(stringResource(titleRes)) },
                        supportingContent = { Text(stringResource(summaryRes)) },
                        leadingContent = {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        modifier = Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }

                donationTiers.forEach { tier ->
                    ListItem(
                        headlineContent = { Text(tier.name) },
                        // tier.price is already localized and currency-formatted by Play.
                        supportingContent = { Text(tier.price) },
                        leadingContent = {
                            Icon(
                                Icons.Outlined.Favorite,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        modifier = Modifier.clickable {
                            (context as? Activity)?.let { viewModel.donate(it, tier.id) }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }

            // Privacy
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_privacy_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_crash_reporting_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.settings_crash_reporting_summary))
                },
                leadingContent = {
                    Icon(
                        Icons.Outlined.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = state.crashReportingEnabled,
                        onCheckedChange = { viewModel.setCrashReportingEnabled(it) },
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_analytics_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.settings_analytics_summary))
                },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Analytics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    Switch(
                        checked = state.analyticsEnabled,
                        onCheckedChange = { viewModel.setAnalyticsEnabled(it) },
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            // Legal
            val context = LocalContext.current

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_privacy_policy)) },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Policy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier = Modifier.clickable {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://betamuncher.com/privacy")),
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_terms_of_use)) },
                leadingContent = {
                    Icon(
                        Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier = Modifier.clickable {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://betamuncher.com/terms")),
                    )
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                ),
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Sign out — clear the session via the ViewModel, then navigate.
            OutlinedButton(
                onClick = { viewModel.logout(onLogout) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 32.dp),
            ) {
                Icon(
                    Icons.Outlined.Logout,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(stringResource(R.string.settings_sign_out))
            }
        }
    }
}
