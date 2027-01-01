package com.librestatic.lightforge

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.librestatic.lightforge.core.data.GalleryAlbumRepository
import com.librestatic.lightforge.core.designsystem.GalleryIcons

/** Asks for the name of a new album, ready to type; the keyboard's Done creates it. */
@Composable
internal fun AlbumNameDialog(
    value: String,
    onValue: (String) -> Unit,
    error: Boolean,
    /** What happens after creating it, shown under the field. */
    hint: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val normalized = value.trim().replace(Regex("\\s+"), " ")
    val tooLong = normalized.length > GalleryAlbumRepository.MaxAlbumNameLength
    val valid = normalized.isNotEmpty() && !tooLong
    val message = when {
        tooLong -> stringResource(R.string.album_create_too_long)
        error -> stringResource(R.string.album_create_failed)
        else -> null
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(GalleryIcons.Album, contentDescription = null) },
        title = { Text(stringResource(R.string.album_create_title)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValue,
                label = { Text(stringResource(R.string.album_name)) },
                isError = message != null,
                supportingText = (message ?: hint)?.let { { Text(it) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm() }),
                modifier = Modifier.focusRequester(focus).testTag("album-create-name"),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = valid, modifier = Modifier.testTag("album-create-confirm")) {
                Text(stringResource(R.string.album_create))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.album_cancel)) } },
    )
}
