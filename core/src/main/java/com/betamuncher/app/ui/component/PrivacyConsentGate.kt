package com.betamuncher.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Shows the first-run setup page until the user has answered it, and [content] after.
 *
 * [content] is told whether setup was finished just now: that page already explained sign-in, so
 * the app can go straight to it.
 *
 * Draws nothing while the stored answer is still being read — the same neutral hold MainActivity
 * uses for its session check — so neither setup nor the app can flash before it is known.
 */
@Composable
fun PrivacyConsentGate(viewModel: PrivacyConsentViewModel = hiltViewModel(), content: @Composable (setupJustFinished: Boolean) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    when (state) {
        PrivacyConsentState.LOADING -> Unit

        PrivacyConsentState.REQUIRED -> FirstRunSetupScreen(
            showCrashReporting = viewModel.canReportCrashes,
            showAnalytics = viewModel.canCaptureAnalytics,
            onFinish = viewModel::accept,
        )

        PrivacyConsentState.COMPLETED -> content(viewModel.setupJustFinished)
    }
}
