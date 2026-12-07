package com.betamuncher.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Shows the first-run privacy dialog until the user has answered it, and [content] after.
 *
 * Draws nothing while the stored answer is still being read — the same neutral hold MainActivity
 * uses for its session check — so neither the dialog nor the app can flash before it is known.
 */
@Composable
fun PrivacyConsentGate(viewModel: PrivacyConsentViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    when (state) {
        PrivacyConsentState.LOADING -> Unit

        PrivacyConsentState.REQUIRED -> PrivacyConsentDialog(
            showCrashReporting = viewModel.canReportCrashes,
            showAnalytics = viewModel.canCaptureAnalytics,
            onAccept = viewModel::accept,
        )

        PrivacyConsentState.COMPLETED -> content()
    }
}
