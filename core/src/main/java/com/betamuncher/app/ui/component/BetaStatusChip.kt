package com.betamuncher.app.ui.component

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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.core.R

@Composable
fun BetaStatusChip(status: BetaStatus, modifier: Modifier = Modifier) {
    val (text, icon, containerColor, contentColor) = when (status) {
        BetaStatus.OPEN -> ChipStyle(
            stringResource(R.string.status_open),
            Icons.Outlined.PersonAdd,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        BetaStatus.ENROLLED -> ChipStyle(
            stringResource(R.string.status_enrolled),
            Icons.Outlined.CheckCircle,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        BetaStatus.FULL -> ChipStyle(
            stringResource(R.string.status_full),
            Icons.Outlined.Lock,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        BetaStatus.NONE -> ChipStyle(
            stringResource(R.string.status_none),
            Icons.Outlined.RemoveCircle,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BetaStatus.UNKNOWN -> ChipStyle(
            stringResource(R.string.status_unknown),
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
                text = text,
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

private data class ChipStyle(
    val text: String,
    val icon: ImageVector,
    val containerColor: androidx.compose.ui.graphics.Color,
    val contentColor: androidx.compose.ui.graphics.Color,
)
