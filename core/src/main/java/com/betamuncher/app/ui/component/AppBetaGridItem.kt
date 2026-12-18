package com.betamuncher.app.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.util.openPlayStoreListing
import com.betamuncher.core.R

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppBetaGridItem(
    app: AppWithBeta,
    onEnroll: (() -> Unit)? = null,
    onLeave: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    onViewChangelog: (() -> Unit)? = null,
    onToggleWatch: (() -> Unit)? = null,
    isEnrolling: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        ListCard(
            modifier = Modifier
                .aspectRatio(1f)
                .combinedClickable(
                    onClick = { context.openPlayStoreListing(app.packageName) },
                    onLongClick = { showMenu = true },
                ),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(app.packageName, app.appName, size = 56.dp)
                    if (isEnrolling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(56.dp),
                            strokeWidth = 3.dp,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BetaStatusChip(status = app.status)
                    if (app.isWatched) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = stringResource(R.string.grid_watching),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            if (onEnroll != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_enroll)) },
                    onClick = {
                        showMenu = false
                        onEnroll()
                    },
                    leadingIcon = { Icon(Icons.Outlined.PersonAdd, contentDescription = null) },
                )
            }
            if (onLeave != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_leave)) },
                    onClick = {
                        showMenu = false
                        onLeave()
                    },
                    leadingIcon = { Icon(Icons.Outlined.PersonRemove, contentDescription = null) },
                )
            }
            if (onToggleWatch != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (app.isWatched) R.string.grid_menu_unwatch else R.string.grid_menu_watch)) },
                    onClick = {
                        showMenu = false
                        onToggleWatch()
                    },
                    leadingIcon = {
                        Icon(
                            if (app.isWatched) Icons.Outlined.NotificationsOff else Icons.Outlined.NotificationAdd,
                            contentDescription = null,
                        )
                    },
                )
            }
            if (onViewChangelog != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_version_history)) },
                    onClick = {
                        showMenu = false
                        onViewChangelog()
                    },
                    leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null) },
                )
            }
            if (onHide != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_hide_app)) },
                    onClick = {
                        showMenu = false
                        onHide()
                    },
                    leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                )
            }
        }
    }
}
