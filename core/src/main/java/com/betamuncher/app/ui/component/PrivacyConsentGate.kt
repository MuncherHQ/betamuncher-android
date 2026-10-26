package com.betamuncher.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun PrivacyConsentGate(viewModel: PrivacyConsentViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val consentCompleted by viewModel.consentCompleted.collectAsStateWithLifecycle()

    if (!consentCompleted) {
        PrivacyConsentDialog(onAccept = viewModel::accept)
    } else {
        content()
    }
}
