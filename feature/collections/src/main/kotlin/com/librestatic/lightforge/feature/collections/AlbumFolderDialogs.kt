package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.librestatic.lightforge.core.designsystem.GalleryIcons

// Dialogs of album folders. Each is a thin Dialog around a *Card composable, so the same content can be
// rendered without a window (Compose Driver cannot capture dialog windows).

@Composable
internal fun albumFolderErrorText(error: AlbumFolderError): String = stringResource(
    when (error) {
        AlbumFolderError.Blank -> R.string.album_folder_error_blank
        AlbumFolderError.TooLong -> R.string.album_folder_error_too_long
        AlbumFolderError.Duplicate -> R.string.album_folder_error_duplicate
        AlbumFolderError.TooDeep -> R.string.album_folder_error_too_deep
        AlbumFolderError.IntoItself -> R.string.album_folder_error_into_itself
        AlbumFolderError.Failed -> R.string.album_folder_error_failed
    },
)

/** Create or rename: asks for a folder name and shows [error] inline until the text changes. */
@Composable
fun AlbumFolderNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    error: AlbumFolderError?,
    working: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    parentLabel: String? = null,
) {
    Dialog(onDismissRequest = { if (!working) onDismiss() }) {
        AlbumFolderNameCard(title, confirmLabel, initialName, error, working, onConfirm, onDismiss, parentLabel)
    }
}

@Composable
internal fun AlbumFolderNameCard(
    title: String,
    confirmLabel: String,
    initialName: String,
    error: AlbumFolderError?,
    working: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    parentLabel: String? = null,
    requestFocus: Boolean = true,
) {
    var name by remember { mutableStateOf(initialName) }
    // The error belongs to the text that was submitted; editing it clears the message.
    var submitted by remember { mutableStateOf(initialName.takeIf { error != null }) }
    val shownError = error?.takeIf { name == submitted }
    val focus = remember { FocusRequester() }
    if (requestFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val confirm = { submitted = name; onConfirm(name) }
    AlbumFolderDialogLayout(
        title = title,
        buttons = {
            TextButton(onClick = onDismiss, enabled = !working) { Text(stringResource(R.string.album_folder_cancel)) }
            TextButton(onClick = confirm, enabled = !working) { Text(confirmLabel) }
        },
    ) {
        parentLabel?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp))
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.album_folder_name_label)) },
            singleLine = true,
            enabled = !working,
            isError = shownError != null,
            supportingText = shownError?.let { { Text(albumFolderErrorText(it)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!working) confirm() }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
    }
}

@Composable
fun AlbumFolderDeleteDialog(name: String, working: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = { if (!working) onDismiss() }) { AlbumFolderDeleteCard(name, working, onConfirm, onDismiss) }
}

@Composable
internal fun AlbumFolderDeleteCard(name: String, working: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlbumFolderDialogLayout(
        title = stringResource(R.string.album_folder_delete_title),
        buttons = {
            TextButton(onClick = onDismiss, enabled = !working) { Text(stringResource(R.string.album_folder_cancel)) }
            TextButton(onClick = onConfirm, enabled = !working) { Text(stringResource(R.string.album_folder_delete)) }
        },
    ) {
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 8.dp))
        Text(stringResource(R.string.album_folder_delete_body), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Tree picker for "Move to folder". [entries] come from [flattenFolderPicker]; the top level is the entry with a null id. */
@Composable
fun AlbumFolderPickerDialog(
    entries: List<FolderPickerEntry>,
    error: AlbumFolderError?,
    working: Boolean,
    onPick: (Long?) -> Unit,
    onNewFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!working) onDismiss() }) { AlbumFolderPickerCard(entries, error, working, onPick, onNewFolder, onDismiss) }
}

@Composable
internal fun AlbumFolderPickerCard(
    entries: List<FolderPickerEntry>,
    error: AlbumFolderError?,
    working: Boolean,
    onPick: (Long?) -> Unit,
    onNewFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlbumFolderDialogLayout(
        title = stringResource(R.string.album_folder_picker_title),
        buttons = { TextButton(onClick = onDismiss, enabled = !working) { Text(stringResource(R.string.album_folder_cancel)) } },
        scrollableContent = true,
    ) {
        error?.let {
            Text(albumFolderErrorText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            item(key = "new") {
                PickerRow(
                    icon = GalleryIcons.CreateNewFolder, label = stringResource(R.string.album_folder_new_ellipsis),
                    depth = 0, enabled = !working, support = null, onClick = onNewFolder,
                )
            }
            items(entries, key = { it.folderId ?: -1L }) { entry ->
                val topLevel = entry.folderId == null
                PickerRow(
                    icon = if (topLevel) GalleryIcons.Collections else GalleryIcons.Folder,
                    label = if (topLevel) stringResource(R.string.album_folder_top_level) else entry.name,
                    depth = entry.depth,
                    enabled = entry.enabled && !working,
                    support = when (entry.disabled) {
                        FolderPickerDisabled.MovedItself -> stringResource(R.string.album_folder_picker_unavailable_self)
                        FolderPickerDisabled.TooDeep -> stringResource(R.string.album_folder_picker_unavailable_deep)
                        null -> null
                    },
                    onClick = { onPick(entry.folderId) },
                    levelDescription = if (topLevel) null else stringResource(R.string.album_folder_picker_level, entry.depth),
                )
            }
        }
    }
}

@Composable
private fun PickerRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    depth: Int,
    enabled: Boolean,
    support: String?,
    onClick: () -> Unit,
    levelDescription: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val content = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    // Indentation is a start padding, so the tree mirrors in right-to-left layouts.
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                levelDescription?.let { contentDescription = "$label. $it" + (support?.let { s -> ". $s" } ?: "") }
            }
            .padding(start = 16.dp * depth, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) colors.onSurfaceVariant else content, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (support != null) Text(support, style = MaterialTheme.typography.bodySmall, color = content, maxLines = 2)
        }
    }
}

/** Container of every folder dialog: a `surfaceContainerHigh` card with the title, the content and right-aligned buttons. */
@Composable
internal fun AlbumFolderDialogLayout(
    title: String,
    buttons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrollableContent: Boolean = false,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 6.dp,
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.size(16.dp))
            if (scrollableContent) Column(Modifier.weight(1f, fill = false)) { content() } else Column { content() }
            Spacer(Modifier.size(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { buttons() }
        }
    }
}
