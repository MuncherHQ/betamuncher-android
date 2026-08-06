package com.betamuncher.app.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.betamuncher.app.ui.theme.BetaMuncherTheme

/**
 * The centred full-screen shell every "nothing to show here" state shares.
 *
 * Kept separate from [EmptyState] because the loading and error states fill the same space with a
 * different lead-in — a progress indicator, an error medallion — but must line up with the plain
 * empty states pixel for pixel. Five screens had grown their own copy of this `Box`/`Column` pair
 * and the enrollment-history one had already drifted out of alignment with the rest.
 */
@Composable
fun EmptyStateLayout(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 48.dp),
            content = content,
        )
    }
}

/**
 * Icon, title and explanatory message, centred — the standard empty state.
 *
 * [action] is an optional trailing slot for a recovery button; it is laid out below the message
 * with the same 24.dp gap the error state uses.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable ColumnScope.() -> Unit)? = null,
) {
    EmptyStateLayout(modifier = modifier) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        EmptyStateText(title = title, message = message)
        if (action != null) {
            Spacer(modifier = Modifier.height(24.dp))
            action()
        }
    }
}

/**
 * The title/message pair on its own, for callers supplying their own lead-in graphic.
 */
@Composable
fun ColumnScope.EmptyStateText(title: String, message: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@PreviewLightDark
@Composable
private fun EmptyStatePreview() {
    BetaMuncherTheme {
        EmptyState(
            icon = Icons.Outlined.Inventory2,
            title = "No beta programs found",
            message = "None of your installed apps have open beta programs right now.",
        )
    }
}
