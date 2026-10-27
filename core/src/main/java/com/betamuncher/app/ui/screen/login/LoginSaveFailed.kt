package com.betamuncher.app.ui.screen.login

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.ui.component.EmptyStateLayout
import com.betamuncher.app.ui.component.EmptyStateText
import com.betamuncher.core.R

/**
 * Shown when Google accepted the sign-in but the encrypted store could not keep the session.
 *
 * Before this screen existed the failure was invisible: login reported success, Home found no
 * session and sent the user back to sign in, and the loop repeated with nothing to say why.
 *
 * [onRetry] writes the session [LoginViewModel] still holds in memory, so it costs no second
 * sign-in. [onStartOver] discards it and reopens the sign-in WebView. Both are disabled while a
 * write is in flight so a second tap cannot race the first one's outcome.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoginSaveFailed(saving: Boolean, onRetry: () -> Unit, onStartOver: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        EmptyStateLayout {
            Surface(
                shape = MaterialTheme.shapes.extraLargeIncreased,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            EmptyStateText(
                title = stringResource(R.string.login_save_failed_title),
                message = stringResource(R.string.login_save_failed_message),
            )
            Spacer(modifier = Modifier.height(24.dp))
            FilledTonalButton(
                onClick = onRetry,
                shapes = ButtonDefaults.shapes(),
                enabled = !saving,
            ) {
                Text(stringResource(R.string.action_retry))
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onStartOver,
                shapes = ButtonDefaults.shapes(),
                enabled = !saving,
            ) {
                Text(stringResource(R.string.login_save_failed_start_over))
            }
        }
    }
}
