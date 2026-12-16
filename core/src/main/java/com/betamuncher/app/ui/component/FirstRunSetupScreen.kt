package com.betamuncher.app.ui.component

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.ui.screen.settings.SettingsRow
import com.betamuncher.app.ui.screen.settings.SettingsSectionHeader
import com.betamuncher.app.ui.screen.settings.SettingsSwitchRow
import com.betamuncher.app.util.needsNotificationPermission
import com.betamuncher.core.R

/**
 * The one page that explains and asks for everything, before sign-in. Nothing is asked later
 * unless the user starts it.
 *
 * Android's own notification prompt appears over this page when the user continues with
 * notifications on, so it is read next to the explanation. Its answer is what gets stored: a
 * refusal leaves the setting off rather than on but silent.
 */
@Composable
fun FirstRunSetupScreen(showCrashReporting: Boolean, showAnalytics: Boolean, onFinish: (SetupChoices) -> Unit) {
    var notifications by rememberSaveable { mutableStateOf(true) }
    var crowdsource by rememberSaveable { mutableStateOf(false) }
    var crashReporting by rememberSaveable { mutableStateOf(false) }
    var analytics by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    fun finish(notificationsAllowed: Boolean) = onFinish(
        SetupChoices(notificationsAllowed, crowdsource, crashReporting, analytics),
    )

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> finish(notificationsAllowed = granted) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.safeDrawingPadding()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                SetupHeader()
                RequiredAccess()
                SettingsSectionHeader(stringResource(R.string.setup_choices_section))
                SettingsSwitchRow(
                    icon = Icons.Outlined.Notifications,
                    title = stringResource(R.string.settings_notifications_title),
                    summary = stringResource(R.string.setup_notifications_summary),
                    checked = notifications,
                    onCheckedChange = { notifications = it },
                )
                SettingsSwitchRow(
                    icon = Icons.Outlined.Groups,
                    title = stringResource(R.string.settings_crowdsource_title),
                    summary = stringResource(R.string.settings_crowdsource_summary),
                    checked = crowdsource,
                    onCheckedChange = { crowdsource = it },
                )
                // Only opt-ins this build can honour are offered: the F-Droid build links no
                // telemetry SDK, and a Play build without keys sends nothing either.
                if (showCrashReporting) {
                    SettingsSwitchRow(
                        icon = Icons.Outlined.BugReport,
                        title = stringResource(R.string.settings_crash_reporting_title),
                        summary = stringResource(R.string.settings_crash_reporting_summary),
                        checked = crashReporting,
                        onCheckedChange = { crashReporting = it },
                    )
                }
                if (showAnalytics) {
                    SettingsSwitchRow(
                        icon = Icons.Outlined.Analytics,
                        title = stringResource(R.string.settings_analytics_title),
                        summary = stringResource(R.string.settings_analytics_summary),
                        checked = analytics,
                        onCheckedChange = { analytics = it },
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
            SetupFooter(
                onContinue = {
                    if (notifications && needsNotificationPermission(context)) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        finish(notificationsAllowed = notifications)
                    }
                },
            )
        }
    }
}

@Composable
private fun SetupHeader() {
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp)) {
        Text(
            text = stringResource(R.string.setup_title),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = stringResource(R.string.setup_message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** The two things the app cannot work without. Explained, not switchable. */
@Composable
private fun RequiredAccess() {
    SettingsSectionHeader(stringResource(R.string.setup_required_section))
    SettingsRow(
        icon = Icons.Outlined.Apps,
        title = stringResource(R.string.setup_installed_apps_title),
        supportingContent = { Text(stringResource(R.string.setup_installed_apps_summary)) },
    )
    SettingsRow(
        icon = Icons.Outlined.Lock,
        title = stringResource(R.string.setup_sign_in_title),
        supportingContent = { Text(stringResource(R.string.login_security_note)) },
    )
}

/** Stays on screen while the page scrolls, so the way forward is always visible. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupFooter(onContinue: () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Button(
            onClick = onContinue,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        ) {
            Text(
                text = stringResource(R.string.login_continue),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        LegalText(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        )
    }
}
