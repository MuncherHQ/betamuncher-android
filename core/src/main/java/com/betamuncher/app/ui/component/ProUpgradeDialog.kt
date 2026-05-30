package com.betamuncher.app.ui.component

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.betamuncher.core.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProUpgradeDialog(
    onDismiss: () -> Unit,
    onSubscribe: () -> Unit,
    priceLabel: String? = null,
) {
    val subscribeLabel = priceLabel?.let { price ->
        stringResource(R.string.home_upgrade_subscribe_price, price)
    } ?: stringResource(R.string.home_upgrade_subscribe)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(stringResource(R.string.home_upgrade_title)) },
        text = { Text(stringResource(R.string.home_upgrade_message)) },
        confirmButton = {
            FilledTonalButton(
                onClick = onSubscribe,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(subscribeLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
