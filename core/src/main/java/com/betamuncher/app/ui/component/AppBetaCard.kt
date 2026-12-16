package com.betamuncher.app.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationAdd
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.util.openPlayStoreListing
import com.betamuncher.core.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun AppBetaCard(
    app: AppWithBeta,
    onOpenBetaPage: () -> Unit,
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
            modifier = Modifier.combinedClickable(
                onClick = { context.openPlayStoreListing(app.packageName) },
                onLongClick = {
                    if (onHide != null) {
                        showMenu = true
                    }
                },
            ),
        ) {
            CardRow {
                AppIcon(app.packageName, app.appName)

                Spacer(modifier = Modifier.width(16.dp))

                AppIdentity(app.appName, app.packageName, Modifier.weight(1f)) {
                    if (app.currentVersion != null) {
                        Text(
                            text = stringResource(R.string.card_version_prefix, app.currentVersion),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                        )
                    }
                }

                if (app.currentVersion != null && onViewChangelog != null) {
                    IconButton(
                        onClick = onViewChangelog,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = stringResource(R.string.card_version_history),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                if (isEnrolling) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    when (app.status) {
                        BetaStatus.OPEN -> {
                            if (onEnroll != null) {
                                FilledTonalButton(
                                    onClick = onEnroll,
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_enroll),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                        }

                        BetaStatus.ENROLLED -> {
                            if (onLeave != null) {
                                OutlinedButton(
                                    onClick = onLeave,
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_leave),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                        }

                        BetaStatus.FULL -> {
                            // The beta page itself is in the long-press menu: a text button beside
                            // the bell leaves no room for the app's name on a narrow phone.
                            if (onToggleWatch != null) {
                                WatchToggle(isWatched = app.isWatched, onToggle = onToggleWatch)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                        }

                        BetaStatus.NONE, BetaStatus.UNKNOWN -> {
                            // No action button
                        }
                    }
                }

                BetaStatusChip(status = app.status)
            }
        }

        CardMenu(
            app = app,
            expanded = showMenu,
            onDismiss = { showMenu = false },
            onOpenBetaPage = onOpenBetaPage,
            onHide = onHide,
            onToggleWatch = onToggleWatch,
        )
    }
}

/** The long-press menu: the actions with no room for a button of their own on the row. */
@Composable
private fun CardMenu(
    app: AppWithBeta,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpenBetaPage: () -> Unit,
    onHide: (() -> Unit)?,
    onToggleWatch: (() -> Unit)?,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        if (app.status == BetaStatus.FULL) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.card_menu_view_beta_page)) },
                onClick = {
                    onDismiss()
                    onOpenBetaPage()
                },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null) },
            )
        } else if (app.isWatched && onToggleWatch != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.grid_menu_unwatch)) },
                onClick = {
                    onDismiss()
                    onToggleWatch()
                },
                leadingIcon = { Icon(Icons.Outlined.NotificationsOff, contentDescription = null) },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_hide_app)) },
            onClick = {
                onHide?.invoke()
                onDismiss()
            },
            leadingIcon = {
                Icon(Icons.Outlined.VisibilityOff, contentDescription = null)
            },
        )
    }
}

/** Fills in while the app is on the Watchlist. The label stays fixed: TalkBack announces on/off itself. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WatchToggle(isWatched: Boolean, onToggle: () -> Unit) {
    IconToggleButton(
        checked = isWatched,
        onCheckedChange = { onToggle() },
        shapes = IconButtonDefaults.toggleableShapes(),
        modifier = Modifier.size(40.dp),
    ) {
        Icon(
            imageVector = if (isWatched) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationAdd,
            contentDescription = stringResource(R.string.card_watch),
            modifier = Modifier.size(20.dp),
        )
    }
}
