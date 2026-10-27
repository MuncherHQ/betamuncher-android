package com.betamuncher.app.ui.screen.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.betamuncher.app.data.model.SortOption
import com.betamuncher.core.R

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeTopBar(
    scrollBehavior: TopAppBarScrollBehavior,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onWishlist: () -> Unit,
    sortOption: SortOption?,
    onSortChanged: (SortOption) -> Unit,
    viewMode: ViewMode?,
    onViewModeChanged: () -> Unit,
) {
    var showSortMenu by remember { mutableStateOf(false) }

    LargeTopAppBar(
        title = { Text(stringResource(R.string.home_title)) },
        actions = {
            // View mode toggle
            if (viewMode != null) {
                IconButton(onClick = onViewModeChanged) {
                    Icon(
                        if (viewMode == ViewMode.LIST) {
                            Icons.Outlined.GridView
                        } else {
                            Icons.Outlined.ViewList
                        },
                        contentDescription = stringResource(R.string.home_toggle_view),
                    )
                }
            }
            // Sort
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.Outlined.Sort, contentDescription = stringResource(R.string.home_sort))
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                ) {
                    SortOption.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(stringResource(option.labelRes())) },
                            onClick = {
                                onSortChanged(option)
                                showSortMenu = false
                            },
                            leadingIcon = if (sortOption == option) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
            // Wishlist
            IconButton(onClick = onWishlist) {
                Icon(Icons.Outlined.Bookmarks, contentDescription = stringResource(R.string.home_wishlist))
            }
            // Refresh
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.home_refresh))
            }
            // Settings
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.home_settings))
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@StringRes
private fun SortOption.labelRes(): Int = when (this) {
    SortOption.STATUS -> R.string.home_sort_status
    SortOption.NAME_ASC -> R.string.home_sort_name_asc
    SortOption.NAME_DESC -> R.string.home_sort_name_desc
    SortOption.RECENTLY_CHECKED -> R.string.home_sort_recently_checked
}
