package com.betamuncher.app.ui.screen.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.ui.component.AppIcon
import com.betamuncher.app.ui.component.AppIdentity
import com.betamuncher.app.ui.component.CardList
import com.betamuncher.app.ui.component.CardRow
import com.betamuncher.app.ui.component.DetailScaffold
import com.betamuncher.app.ui.component.EmptyState
import com.betamuncher.app.ui.component.ListCard
import com.betamuncher.core.R

@Composable
fun HiddenAppsScreen(onBack: () -> Unit, viewModel: HiddenAppsViewModel = hiltViewModel()) {
    val hiddenApps by viewModel.hiddenApps.collectAsStateWithLifecycle()

    DetailScaffold(
        title = stringResource(R.string.hidden_apps_title),
        onBack = onBack,
    ) { padding ->
        if (hiddenApps.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.VisibilityOff,
                title = stringResource(R.string.hidden_apps_empty_title),
                message = stringResource(R.string.hidden_apps_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            CardList(modifier = Modifier.padding(padding)) {
                items(hiddenApps, key = { it.packageName }) { app ->
                    HiddenAppCard(
                        app = app,
                        onUnhide = { viewModel.unhideApp(app.packageName) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HiddenAppCard(app: BetaStatusEntity, onUnhide: () -> Unit, modifier: Modifier = Modifier) {
    ListCard(modifier = modifier) {
        CardRow {
            AppIcon(app.packageName, app.appName)

            Spacer(modifier = Modifier.width(16.dp))

            AppIdentity(app.appName, app.packageName, Modifier.weight(1f))

            Spacer(modifier = Modifier.width(12.dp))

            FilledTonalButton(
                onClick = onUnhide,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    text = stringResource(R.string.action_unhide),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}
