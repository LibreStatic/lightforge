package com.librestatic.lightforge.feature.folders

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * The single-file rename dialog. "Use a pattern" sits under the field rather than beside Cancel, so
 * the dialog's action row keeps two buttons on a 320 dp screen and in any language.
 */
@Composable
fun RenameFileDialog(
    title: String,
    fieldLabel: String,
    value: String,
    onValueChange: (String) -> Unit,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    usePatternLabel: String,
    onUsePattern: () -> Unit,
    cancelLabel: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    label = { Text(fieldLabel) },
                )
                TextButton(onClick = onUsePattern) { Text(usePatternLabel) }
            }
        },
        confirmButton = { TextButton(enabled = confirmEnabled, onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancelLabel) } },
    )
}
