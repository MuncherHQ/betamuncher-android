package com.betamuncher.app.ui.screen.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.donation.DonationLink
import com.betamuncher.app.donation.DonationTier
import com.betamuncher.app.ui.component.DetailScaffold
import com.betamuncher.app.worker.DeviceDataDeletionStatus
import com.betamuncher.core.R
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onNavigateToHiddenApps: () -> Unit,
    onNavigateToEnrollmentHistory: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deviceDataDeletionStatus by viewModel.deviceDataDeletionStatus.collectAsStateWithLifecycle()
    val donationTiers by viewModel.donationTiers.collectAsStateWithLifecycle()
    // Not collected: fixed for the lifetime of the build, so there is nothing to observe.
    val externalLinks = viewModel.externalLinks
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
        DeleteSharedDataDialog(
            onConfirm = {
                viewModel.confirmDeleteSharedData()
                scope.launch { snackbarHostState.showSnackbar(deletionScheduledMessage) }
            },
            onDismiss = { viewModel.dismissDeleteSharedDataPrompt() },
        )
    }

    DetailScaffold(
        title = stringResource(R.string.settings_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            // Notifications toggle
            NotificationsRow(
                checked = state.notificationsEnabled,
                onCheckedChange = { viewModel.setNotificationsEnabled(it) },
            )

            // Check interval
            CheckIntervalRow(
                selectedHours = state.checkIntervalHours,
                onSelect = { viewModel.setCheckInterval(it) },
            )

            // Crowdsource toggle
            SettingsSwitchRow(
                icon = Icons.Outlined.Groups,
                title = stringResource(R.string.settings_crowdsource_title),
                summary = stringResource(R.string.settings_crowdsource_summary),
                checked = state.crowdsourceEnabled,
                onCheckedChange = { viewModel.setCrowdsourceEnabled(it) },
            )
            DeviceDataDeletionRow(
                status = deviceDataDeletionStatus,
                onRetry = { viewModel.retryDeviceDataDeletion() },
            )

            // Hidden apps
            SettingsNavRow(
                icon = Icons.Outlined.VisibilityOff,
                title = stringResource(R.string.settings_hidden_apps_title),
                onClick = onNavigateToHiddenApps,
                summary = stringResource(R.string.settings_hidden_apps_summary),
            )

            // The manual fallback for when Google changes the page that in-app enrollment reads.
            // The stored preference is the opposite, "enroll in the app", so a saved choice keeps
            // its meaning.
            SettingsSwitchRow(
                icon = Icons.Outlined.OpenInBrowser,
                title = stringResource(R.string.settings_enroll_in_browser_title),
                summary = stringResource(R.string.settings_enroll_in_browser_summary),
                checked = !state.inAppEnrollmentEnabled,
                onCheckedChange = { viewModel.setInAppEnrollmentEnabled(!it) },
            )

            SettingsSwitchRow(
                icon = Icons.Outlined.Science,
                title = stringResource(R.string.settings_auto_enroll_title),
                summary = stringResource(R.string.settings_auto_enroll_summary),
                checked = state.autoEnrollEnabled,
                onCheckedChange = { viewModel.setAutoEnrollEnabled(it) },
            )

            SettingsNavRow(
                icon = Icons.Outlined.History,
                title = stringResource(R.string.settings_enrollment_history_title),
                onClick = onNavigateToEnrollmentHistory,
                summary = stringResource(R.string.settings_enrollment_history_summary),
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
                SupportSection(
                    externalLinks = externalLinks,
                    donationTiers = donationTiers,
                    onOpenLink = { url ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    onDonate = { tierId ->
                        (context as? Activity)?.let { viewModel.donate(it, tierId) }
                    },
                )
            }

            // Privacy: telemetry opt-ins, shown only for what this build can send. Omitted with
            // its header when neither applies (every F-Droid build), like the support section.
            if (viewModel.canReportCrashes || viewModel.canCaptureAnalytics) {
                Spacer(modifier = Modifier.height(8.dp))
                PrivacySection(
                    showCrashReporting = viewModel.canReportCrashes,
                    showAnalytics = viewModel.canCaptureAnalytics,
                    crashReportingEnabled = state.crashReportingEnabled,
                    analyticsEnabled = state.analyticsEnabled,
                    onCrashReportingChange = { viewModel.setCrashReportingEnabled(it) },
                    onAnalyticsChange = { viewModel.setAnalyticsEnabled(it) },
                )
            }

            LegalSection(
                onOpenUrl = { url ->
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                },
            )

            Spacer(modifier = Modifier.height(24.dp))

            SignOutButton(onClick = { viewModel.logout(onLogout) })
        }
    }
}

/**
 * Confirmation for wiping data already shared with the crowdsource backend.
 *
 * Dismissing (back press / outside tap) means "keep" — never destroy data by default. Crowdsourcing
 * is already off by the time this shows; the only question is what happens to the past data.
 */
@Composable
private fun DeleteSharedDataDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
        title = { Text(stringResource(R.string.crowdsource_delete_dialog_title)) },
        text = { Text(stringResource(R.string.crowdsource_delete_dialog_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.crowdsource_delete_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.crowdsource_delete_dialog_keep))
            }
        },
    )
}

/**
 * Where a requested deletion of previously shared data stands, under the crowdsource toggle.
 *
 * Uploads are refused until a started deletion lands, so a deletion that stalled would otherwise
 * look like crowdsourcing that silently stopped working. Shows nothing when nothing is pending.
 */
@Composable
private fun DeviceDataDeletionRow(status: DeviceDataDeletionStatus, onRetry: () -> Unit) {
    when (status) {
        DeviceDataDeletionStatus.NONE -> Unit

        DeviceDataDeletionStatus.PENDING -> SettingsRow(
            icon = Icons.Outlined.DeleteSweep,
            title = stringResource(R.string.crowdsource_delete_pending_title),
            supportingContent = { Text(stringResource(R.string.crowdsource_delete_pending_summary)) },
        )

        DeviceDataDeletionStatus.FAILED -> SettingsRow(
            icon = Icons.Outlined.ErrorOutline,
            title = stringResource(R.string.crowdsource_delete_failed_title),
            supportingContent = { Text(stringResource(R.string.crowdsource_delete_failed_summary)) },
            trailingContent = {
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.action_retry))
                }
            },
        )
    }
}

/**
 * Notification toggle, which on API 33+ has to acquire a runtime permission before it can mean
 * anything.
 *
 * Switching on without POST_NOTIFICATIONS asks for it and defers to the user's answer — the
 * preference is set from the grant result, not from the tap, so a denied prompt leaves the switch
 * off rather than silently on-but-inert. Below API 33 the permission does not exist and the tap
 * applies directly.
 */
@Composable
private fun NotificationsRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onCheckedChange(granted)
    }

    SettingsSwitchRow(
        icon = Icons.Outlined.Notifications,
        title = stringResource(R.string.settings_notifications_title),
        summary = stringResource(R.string.settings_notifications_summary),
        checked = checked,
        onCheckedChange = { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onCheckedChange(enabled)
            }
        },
    )
}

/** Crash-reporting and analytics opt-ins. Both start off and are honoured per flavor. */
@Composable
private fun PrivacySection(
    showCrashReporting: Boolean,
    showAnalytics: Boolean,
    crashReportingEnabled: Boolean,
    analyticsEnabled: Boolean,
    onCrashReportingChange: (Boolean) -> Unit,
    onAnalyticsChange: (Boolean) -> Unit,
) {
    SettingsSectionHeader(stringResource(R.string.settings_privacy_section))

    if (showCrashReporting) {
        SettingsSwitchRow(
            icon = Icons.Outlined.BugReport,
            title = stringResource(R.string.settings_crash_reporting_title),
            summary = stringResource(R.string.settings_crash_reporting_summary),
            checked = crashReportingEnabled,
            onCheckedChange = onCrashReportingChange,
        )
    }

    if (showAnalytics) {
        SettingsSwitchRow(
            icon = Icons.Outlined.Analytics,
            title = stringResource(R.string.settings_analytics_title),
            summary = stringResource(R.string.settings_analytics_summary),
            checked = analyticsEnabled,
            onCheckedChange = onAnalyticsChange,
        )
    }
}

/** How often the background sync runs, as a row of mutually exclusive chips. */
@Composable
private fun CheckIntervalRow(selectedHours: Long, onSelect: (Long) -> Unit) {
    SettingsRow(
        icon = Icons.Outlined.Schedule,
        title = stringResource(R.string.settings_check_interval_title),
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_check_interval_summary))
                Spacer(modifier = Modifier.height(12.dp))
                Row {
                    CHECK_INTERVAL_CHOICES.forEach { hours ->
                        FilterChip(
                            selected = selectedHours == hours,
                            onClick = { onSelect(hours) },
                            label = { Text(stringResource(R.string.settings_check_interval_hours, hours)) },
                            shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                        )
                        if (hours != CHECK_INTERVAL_CHOICES.last()) {
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                }
            }
        },
    )
}

private val CHECK_INTERVAL_CHOICES = listOf(1L, 3L, 6L, 12L, 24L)

/**
 * External funding links and the in-app tip jar.
 *
 * Callers are responsible for omitting this entirely when both lists are empty — see the comment at
 * the call site for why the header must not be rendered on its own.
 */
@Composable
private fun SupportSection(
    externalLinks: List<DonationLink>,
    donationTiers: List<DonationTier>,
    onOpenLink: (String) -> Unit,
    onDonate: (String) -> Unit,
) {
    SettingsSectionHeader(stringResource(R.string.settings_support_section))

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

        SettingsNavRow(
            icon = icon,
            title = stringResource(titleRes),
            onClick = { onOpenLink(link.url) },
            summary = stringResource(summaryRes),
        )
    }

    donationTiers.forEach { tier ->
        SettingsNavRow(
            icon = Icons.Outlined.Favorite,
            title = tier.name,
            onClick = { onDonate(tier.id) },
            // tier.price is already localized and currency-formatted by Play.
            summary = tier.price,
        )
    }
}

/** Privacy policy and terms, both opened in the browser. */
@Composable
private fun LegalSection(onOpenUrl: (String) -> Unit) {
    SettingsNavRow(
        icon = Icons.Outlined.Policy,
        title = stringResource(R.string.settings_privacy_policy),
        onClick = { onOpenUrl("https://betamuncher.com/privacy") },
    )

    SettingsNavRow(
        icon = Icons.Outlined.Description,
        title = stringResource(R.string.settings_terms_of_use),
        onClick = { onOpenUrl("https://betamuncher.com/terms") },
    )
}

/** Clears the session via the ViewModel, then navigates away. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SignOutButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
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
