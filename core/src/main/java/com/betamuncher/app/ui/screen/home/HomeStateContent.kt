package com.betamuncher.app.ui.screen.home

import androidx.annotation.StringRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.ui.component.EmptyState
import com.betamuncher.app.ui.component.EmptyStateLayout
import com.betamuncher.app.ui.component.EmptyStateText
import com.betamuncher.core.R

/** First load only: nothing is on screen yet, so the scan's progress takes the whole screen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoadingContent(progress: RefreshProgress?, modifier: Modifier = Modifier) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress?.fraction ?: 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "progress",
    )

    EmptyStateLayout(modifier) {
        if (progress != null && progress.total > 0) {
            Text(
                text = stringResource(R.string.home_loading_checking),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.home_loading_apps_count, progress.checked, progress.total),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))
            LinearWavyProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth(),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        } else {
            Text(
                text = stringResource(R.string.home_loading_preparing),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(24.dp))
            LoadingIndicator(
                modifier = Modifier.size(48.dp),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * A rescan's progress, shown above a list that stays on screen. Rescans used to swap the whole
 * list for [LoadingContent], which threw away the user's scroll position on every refresh.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RefreshProgressBar(
    progress: RefreshProgress,
    modifier: Modifier = Modifier,
    @StringRes label: Int = R.string.home_refresh_progress,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.fraction,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "refreshProgress",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        if (progress.total > 0) {
            LinearWavyProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth(),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        } else {
            LinearWavyProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (progress.total > 0) {
                stringResource(label, progress.checked, progress.total)
            } else {
                stringResource(R.string.home_loading_preparing)
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun EmptyContent(modifier: Modifier = Modifier) {
    EmptyState(
        icon = Icons.Outlined.Inventory2,
        title = stringResource(R.string.home_empty_title),
        message = stringResource(R.string.home_empty_message),
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ErrorContent(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyStateLayout(modifier) {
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
        EmptyStateText(title = stringResource(R.string.home_error_title), message = message)
        Spacer(modifier = Modifier.height(24.dp))
        FilledTonalButton(
            onClick = onRetry,
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(R.string.action_retry))
        }
    }
}
