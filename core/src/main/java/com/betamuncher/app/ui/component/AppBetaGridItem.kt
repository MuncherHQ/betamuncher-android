package com.betamuncher.app.ui.component

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.betamuncher.app.data.model.AppWithBeta
import com.betamuncher.app.util.IconLoadDispatcher
import com.betamuncher.core.R

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppBetaGridItem(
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
            modifier = Modifier
                .aspectRatio(1f)
                .combinedClickable(
                    onClick = {
                        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${app.packageName}"))
                        try {
                            context.startActivity(marketIntent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${app.packageName}"))
                            context.startActivity(webIntent)
                        }
                    },
                    onLongClick = { showMenu = true },
                ),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = appIcon,
                        contentDescription = app.appName,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape),
                    )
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
                BetaStatusChip(status = app.status)
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            if (onEnroll != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_enroll)) },
                    onClick = { showMenu = false; onEnroll() },
                    leadingIcon = { Icon(Icons.Outlined.PersonAdd, contentDescription = null) },
                )
            }
            if (onLeave != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_leave)) },
                    onClick = { showMenu = false; onLeave() },
                    leadingIcon = { Icon(Icons.Outlined.PersonRemove, contentDescription = null) },
                )
            }
            if (onViewChangelog != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_version_history)) },
                    onClick = { showMenu = false; onViewChangelog() },
                    leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null) },
                )
            }
            if (onHide != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.grid_menu_hide_app)) },
                    onClick = { showMenu = false; onHide() },
                    leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                )
            }
        }
    }
}
