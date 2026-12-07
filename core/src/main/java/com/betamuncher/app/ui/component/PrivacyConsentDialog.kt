package com.betamuncher.app.ui.component

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.betamuncher.core.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PrivacyConsentDialog(
    showCrashReporting: Boolean,
    showAnalytics: Boolean,
    onAccept: (
        crashReportingEnabled: Boolean,
        analyticsEnabled: Boolean,
        crowdsourceEnabled: Boolean,
    ) -> Unit,
) {
    var crashReporting by remember { mutableStateOf(false) }
    var analytics by remember { mutableStateOf(false) }
    var crowdsource by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val linkColor = MaterialTheme.colorScheme.primary

    AlertDialog(
        onDismissRequest = { /* first-run gate — no dismiss without accepting */ },
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(stringResource(R.string.privacy_consent_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.privacy_consent_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                // Only opt-ins this build can honour are offered: the F-Droid build links no
                // telemetry SDK, and a Play build without keys sends nothing either.
                if (showCrashReporting) {
                    PrivacyToggleRow(
                        title = stringResource(R.string.settings_crash_reporting_title),
                        summary = stringResource(R.string.settings_crash_reporting_summary),
                        checked = crashReporting,
                        onCheckedChange = { crashReporting = it },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (showAnalytics) {
                    PrivacyToggleRow(
                        title = stringResource(R.string.settings_analytics_title),
                        summary = stringResource(R.string.settings_analytics_summary),
                        checked = analytics,
                        onCheckedChange = { analytics = it },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                PrivacyToggleRow(
                    title = stringResource(R.string.settings_crowdsource_title),
                    summary = stringResource(R.string.settings_crowdsource_summary),
                    checked = crowdsource,
                    onCheckedChange = { crowdsource = it },
                )
                Spacer(modifier = Modifier.height(12.dp))
                val legalText = buildAnnotatedString {
                    append(stringResource(R.string.privacy_consent_legal_prefix))
                    withLink(
                        LinkAnnotation.Clickable("privacy") {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://betamuncher.com/privacy")),
                            )
                        },
                    ) {
                        pushStyle(SpanStyle(color = linkColor))
                        append(stringResource(R.string.login_legal_privacy))
                        pop()
                    }
                }
                Text(
                    text = legalText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAccept(crashReporting, analytics, crowdsource) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.privacy_consent_continue))
            }
        },
    )
}

@Composable
private fun PrivacyToggleRow(title: String, summary: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
