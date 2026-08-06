package com.betamuncher.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Vertically scrolling list of [ListCard]s, with the inset and spacing every card list uses.
 *
 * Pass the scaffold's content padding through [modifier] — `CardList(Modifier.padding(padding))` —
 * rather than folding it into `contentPadding`, so the cards scroll under the collapsing top bar
 * instead of being clipped by it.
 */
@Composable
fun CardList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** Surface every list row sits on. */
@Composable
fun ListCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        content = content,
    )
}

/**
 * Clickable [ListCard].
 *
 * Rows needing a long-press as well should use the plain overload and put their own
 * `Modifier.combinedClickable` on it — Surface's `onClick` has no long-press counterpart.
 */
@Composable
fun ListCard(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        content = content,
    )
}

/** The padded, vertically centred row that fills a [ListCard]. */
@Composable
fun CardRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * An app's name over its package name — the two-line identity block shared by the installed-app,
 * hidden-app and wishlist rows.
 *
 * Both lines are single-line and ellipsized: package names are long, frequently share a prefix,
 * and wrapping them pushes the row's trailing action off-screen on narrow displays.
 */
@Composable
fun AppIdentity(
    appName: String,
    packageName: String,
    modifier: Modifier = Modifier,
    supporting: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(modifier = modifier) {
        Text(
            text = appName,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = packageName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        supporting?.invoke(this)
    }
}
