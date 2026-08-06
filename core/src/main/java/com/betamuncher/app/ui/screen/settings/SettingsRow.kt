package com.betamuncher.app.ui.screen.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * The rows Settings is built from.
 *
 * Every one of them is a Material `ListItem` with the same transparent container and the same
 * `onSurfaceVariant` leading icon — settings sit directly on the scaffold background here, so a
 * row that keeps `ListItem`'s default container paints a visible block against its neighbours.
 * That pairing was repeated thirteen times before these wrappers existed, which is thirteen
 * chances for one row to look subtly unlike the rest.
 */
@Composable
internal fun SettingsSectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** A setting the user turns on and off. */
@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsRow(
        icon = icon,
        title = title,
        modifier = modifier,
        supportingContent = { Text(summary) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        },
    )
}

/** A row that navigates somewhere — another screen, or out to the browser. */
@Composable
internal fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    SettingsRow(
        icon = icon,
        title = title,
        modifier = modifier.clickable(onClick = onClick),
        supportingContent = summary?.let { { Text(it) } },
    )
}

/**
 * Base row: leading icon, title, and whatever the caller puts underneath.
 *
 * Exposed for the rows whose supporting content is more than a line of text — the check-interval
 * row carries a chip group.
 */
@Composable
internal fun SettingsRow(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    ListItem(
        supportingContent = supportingContent,
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = trailingContent,
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) {
        Text(title)
    }
}
