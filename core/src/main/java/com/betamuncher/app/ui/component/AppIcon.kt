package com.betamuncher.app.ui.component

import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.betamuncher.app.util.IconLoadDispatcher
import kotlinx.coroutines.withContext

/** Diameter used wherever an app icon sits in a list row. */
val AppIconSize: Dp = 44.dp

/**
 * Loads the launcher icon for [packageName] off the main thread, re-loading when the package
 * changes.
 *
 * The load is confined to [IconLoadDispatcher] rather than plain `Dispatchers.IO` on purpose:
 * `getApplicationIcon` is a Binder call, and a fast scroll through a few hundred installed apps
 * will otherwise put a few hundred of them in flight at once. Every caller has to opt into that
 * same limited-parallelism pool, which is the reason this is a shared hook and not three
 * copy-pasted `produceState` blocks.
 *
 * Resolves to `null` for a package that has since been uninstalled, which [AppIcon] renders as
 * empty space.
 */
@Composable
fun rememberAppIcon(packageName: String): State<Drawable?> {
    val context = LocalContext.current
    return produceState<Drawable?>(initialValue = null, packageName) {
        value = withContext(IconLoadDispatcher) {
            try {
                context.packageManager.getApplicationIcon(packageName)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Circular app icon for [packageName], loaded via [rememberAppIcon]. */
@Composable
fun AppIcon(packageName: String, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = AppIconSize) {
    val icon by rememberAppIcon(packageName)
    AsyncImage(
        model = icon,
        contentDescription = contentDescription,
        modifier = modifier
            .size(size)
            .clip(CircleShape),
    )
}
