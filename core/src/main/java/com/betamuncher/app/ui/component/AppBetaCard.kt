package com.betamuncher.app.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.betamuncher.app.util.openBetaEnrollment
import com.betamuncher.app.util.openPlayStoreListing
import com.betamuncher.core.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun AppBetaCard(
    app: AppWithBeta,
    onEnroll: (() -> Unit)? = null,
    onLeave: (() -> Unit)? = null,
    onHide: (() -> Unit)? = null,
    onViewChangelog: (() -> Unit)? = null,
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
                            val leaveAction = onLeave ?: { context.openBetaEnrollment(app.packageName) }
                            OutlinedButton(
                                onClick = leaveAction,
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_leave),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        BetaStatus.FULL -> {
                            TextButton(
                                onClick = { context.openBetaEnrollment(app.packageName) },
                            ) {
                                Text(
                                    text = stringResource(R.string.action_view),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        BetaStatus.NONE, BetaStatus.UNKNOWN -> {
                            // No action button
                        }
                    }
                }

                BetaStatusChip(status = app.status)
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_hide_app)) },
                onClick = {
                    onHide?.invoke()
                    showMenu = false
                },
                leadingIcon = {
                    Icon(Icons.Outlined.VisibilityOff, contentDescription = null)
                },
            )
        }
    }
}
