package com.betamuncher.app.ui.component

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.util.IconLoadDispatcher
import com.betamuncher.app.data.model.BetaStatus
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
    val appIcon by produceState<android.graphics.drawable.Drawable?>(initialValue = null, app.packageName) {
        value = kotlinx.coroutines.withContext(IconLoadDispatcher) {
            try { context.packageManager.getApplicationIcon(app.packageName) }
            catch (_: Exception) { null }
        }
    }
    var showMenu by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            modifier = Modifier.combinedClickable(
                onClick = {
                    val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${app.packageName}"))
                    try {
                        context.startActivity(marketIntent)
                    } catch (_: android.content.ActivityNotFoundException) {
                        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${app.packageName}"))
                        context.startActivity(webIntent)
                    }
                },
                onLongClick = {
                    if (onHide != null) {
                        showMenu = true
                    }
                },
            ),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = appIcon,
                contentDescription = app.appName,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape),
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (app.currentVersion != null) {
                    Text(
                        text = stringResource(R.string.card_version_prefix, app.currentVersion!!),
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
                        val leaveAction = onLeave ?: {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://play.google.com/apps/testing/${app.packageName}"),
                            )
                            context.startActivity(intent)
                        }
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
                            onClick = {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://play.google.com/apps/testing/${app.packageName}"),
                                )
                                context.startActivity(intent)
                            },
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
