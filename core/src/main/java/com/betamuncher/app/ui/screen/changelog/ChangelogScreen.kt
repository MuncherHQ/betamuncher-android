package com.betamuncher.app.ui.screen.changelog

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.local.entity.BetaVersionEntity
import com.betamuncher.app.ui.component.CardList
import com.betamuncher.app.ui.component.DetailScaffold
import com.betamuncher.app.ui.component.EmptyState
import com.betamuncher.app.ui.component.ListCard
import com.betamuncher.core.R

@Composable
fun ChangelogScreen(onBack: () -> Unit, viewModel: ChangelogViewModel = hiltViewModel()) {
    val versions by viewModel.versions.collectAsStateWithLifecycle()

    DetailScaffold(
        title = viewModel.appName,
        onBack = onBack,
    ) { padding ->
        if (versions.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.History,
                title = stringResource(R.string.changelog_empty_title),
                message = stringResource(R.string.changelog_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            CardList(modifier = Modifier.padding(padding)) {
                items(versions, key = { it.id }) { version ->
                    VersionCard(
                        version = version,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun VersionCard(version: BetaVersionEntity, modifier: Modifier = Modifier) {
    val relativeTime = DateUtils.getRelativeTimeSpanString(
        version.detectedAt,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()

    ListCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.changelog_version_prefix, version.version),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.changelog_version_code, version.versionCode, relativeTime),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!version.changelog.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = version.changelog,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
