package com.betamuncher.app.ui.screen.enrollmenthistory

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betamuncher.app.data.model.EnrollmentRecord
import com.betamuncher.app.data.model.EnrollmentSource
import com.betamuncher.app.data.model.EnrollmentStatus
import com.betamuncher.app.ui.component.DetailScaffold
import com.betamuncher.app.ui.component.EmptyState
import com.betamuncher.core.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun EnrollmentHistoryScreen(onBack: () -> Unit, viewModel: EnrollmentHistoryViewModel = hiltViewModel()) {
    val records by viewModel.records.collectAsStateWithLifecycle()
    val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm")
        .withZone(ZoneId.systemDefault())

    DetailScaffold(
        title = stringResource(R.string.enrollment_history_title),
        onBack = onBack,
    ) { padding ->
        if (records.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.History,
                title = stringResource(R.string.enrollment_history_empty_title),
                message = stringResource(R.string.enrollment_history_empty_message),
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                // The same identity EnrollmentHistoryStore de-duplicates on, so keys stay unique now
                // that an enroll and a leave can both be logged for one package.
                items(records, key = { "${it.packageName}:${it.enrolledAt.toEpochMilli()}:${it.status}" }) { record ->
                    ListItem(
                        supportingContent = {
                            Text(
                                stringResource(
                                    R.string.enrollment_history_entry,
                                    stringResource(record.labelRes()),
                                    formatter.format(record.enrolledAt),
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(record.appName)
                    }
                }
            }
        }
    }
}

/** Auto-enroll joins betas the user never tapped, so its entries say so. Only users leave betas. */
@StringRes
private fun EnrollmentRecord.labelRes(): Int = when (status) {
    EnrollmentStatus.ENROLLED -> when (source) {
        EnrollmentSource.MANUAL -> R.string.enrollment_history_status_enrolled
        EnrollmentSource.AUTOMATIC -> R.string.enrollment_history_status_auto_enrolled
    }

    EnrollmentStatus.LEFT -> R.string.enrollment_history_status_left
}
