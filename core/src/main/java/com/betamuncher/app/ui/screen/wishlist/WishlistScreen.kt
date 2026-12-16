package com.betamuncher.app.ui.screen.wishlist

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.model.BetaStatus
import com.betamuncher.app.ui.component.AddToWishlistDialog
import com.betamuncher.app.ui.component.AppIdentity
import com.betamuncher.app.ui.component.BetaStatusChip
import com.betamuncher.app.ui.component.CardList
import com.betamuncher.app.ui.component.CardRow
import com.betamuncher.app.ui.component.DetailScaffold
import com.betamuncher.app.ui.component.EmptyState
import com.betamuncher.app.ui.component.ListCard
import com.betamuncher.app.ui.component.rememberBetaPageOpener
import com.betamuncher.core.R

@Composable
fun WishlistScreen(onBack: () -> Unit, viewModel: WishlistViewModel = hiltViewModel()) {
    val items by viewModel.wishlistItems.collectAsStateWithLifecycle()
    val openBetaPage = rememberBetaPageOpener(onReturn = viewModel::recheckApp)
    var showAddDialog by remember { mutableStateOf(false) }

    DetailScaffold(
        title = stringResource(R.string.wishlist_title),
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.wishlist_add_app))
            }
        },
    ) { padding ->
        if (items.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Bookmarks,
                title = stringResource(R.string.wishlist_empty_title),
                message = stringResource(R.string.wishlist_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            CardList(modifier = Modifier.padding(padding)) {
                items(items, key = { it.packageName }) { item ->
                    WishlistCard(
                        item = item,
                        onClick = { openBetaPage(item.packageName) },
                        onRemove = { viewModel.removeFromWishlist(item.packageName) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddToWishlistDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { packageName ->
                viewModel.addToWishlist(packageName)
                showAddDialog = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WishlistCard(item: WishlistEntity, onClick: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    ListCard(onClick = onClick, modifier = modifier) {
        CardRow {
            AppIdentity(item.appName ?: item.packageName, item.packageName, Modifier.weight(1f))

            Spacer(modifier = Modifier.width(12.dp))

            OutlinedButton(
                onClick = onRemove,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    text = stringResource(R.string.action_remove),
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            if (item.currentStatus != null) {
                Spacer(modifier = Modifier.width(8.dp))
                val status = try {
                    BetaStatus.valueOf(item.currentStatus)
                } catch (_: Exception) {
                    BetaStatus.UNKNOWN
                }
                BetaStatusChip(status = status)
            }
        }
    }
}
