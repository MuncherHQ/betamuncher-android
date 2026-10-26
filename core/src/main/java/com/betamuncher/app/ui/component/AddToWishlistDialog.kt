package com.betamuncher.app.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.betamuncher.app.util.PackageNameValidator
import com.betamuncher.core.R

@Composable
fun AddToWishlistDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var packageName by remember { mutableStateOf("") }
    val isValid = PackageNameValidator.isValid(packageName)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(stringResource(R.string.wishlist_dialog_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.wishlist_dialog_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                TextField(
                    value = packageName,
                    // Never lowercase: package names are case-sensitive, and folding them made apps
                    // like com.UCMobile.intl impossible to add. A pasted Play link collapses to the
                    // package it names, so the field always shows exactly what Add will save.
                    onValueChange = { packageName = PackageNameValidator.fromUserInput(it) },
                    label = { Text(stringResource(R.string.wishlist_dialog_label)) },
                    placeholder = { Text(stringResource(R.string.wishlist_dialog_placeholder)) },
                    singleLine = true,
                    isError = packageName.isNotBlank() && !isValid,
                    supportingText = if (packageName.isNotBlank() && !isValid) {
                        { Text(stringResource(R.string.wishlist_dialog_error)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(packageName) },
                enabled = isValid,
            ) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
