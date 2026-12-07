package com.betamuncher.app.ui.component

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.RemoveCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.ui.theme.StatusEnrolledDark
import com.betamuncher.app.ui.theme.StatusEnrolledLight
import com.betamuncher.app.ui.theme.StatusFullDark
import com.betamuncher.app.ui.theme.StatusFullLight
import com.betamuncher.app.ui.theme.StatusOpenDark
import com.betamuncher.app.ui.theme.StatusOpenLight
import com.betamuncher.core.R

/**
 * The label for this status. Every surface that names a status reads it from here, so a filter
 * chip and the row chips it selects cannot word the same status differently.
 */
@StringRes
fun BetaStatus.labelRes(): Int = when (this) {
    BetaStatus.OPEN -> R.string.status_open
    BetaStatus.ENROLLED -> R.string.status_enrolled
    BetaStatus.FULL -> R.string.status_full
    BetaStatus.NONE -> R.string.status_none
    BetaStatus.UNKNOWN -> R.string.status_unknown
}

@Composable
fun BetaStatusChip(status: BetaStatus, modifier: Modifier = Modifier) {
    // Status colours are fixed rather than dynamic, so the three active states always read apart.
    val dark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE
    val (icon, containerColor, contentColor) = when (status) {
        BetaStatus.OPEN -> ChipStyle(
            Icons.Outlined.PersonAdd,
            if (dark) StatusOpenDark else StatusOpenLight,
            if (dark) StatusOpenLight else StatusOpenDark,
        )

        BetaStatus.ENROLLED -> ChipStyle(
            Icons.Outlined.CheckCircle,
            if (dark) StatusEnrolledDark else StatusEnrolledLight,
            if (dark) StatusEnrolledLight else StatusEnrolledDark,
        )

        BetaStatus.FULL -> ChipStyle(
            Icons.Outlined.Lock,
            if (dark) StatusFullDark else StatusFullLight,
            if (dark) StatusFullLight else StatusFullDark,
        )

        BetaStatus.NONE -> ChipStyle(
            Icons.Outlined.RemoveCircle,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        BetaStatus.UNKNOWN -> ChipStyle(
            Icons.Outlined.HelpOutline,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(status.labelRes()),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun BetaStatusChipPreview() {
    com.betamuncher.app.ui.theme.BetaMuncherTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BetaStatus.entries.forEach { status ->
                BetaStatusChip(status = status)
            }
        }
    }
}

private const val DARK_SURFACE_LUMINANCE = 0.5f

private data class ChipStyle(
    val icon: ImageVector,
    val containerColor: androidx.compose.ui.graphics.Color,
    val contentColor: androidx.compose.ui.graphics.Color,
)
