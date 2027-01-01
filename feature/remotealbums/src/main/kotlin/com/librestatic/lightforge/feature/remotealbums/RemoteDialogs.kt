package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import java.util.Date
import kotlinx.coroutines.delay

/** The dialogs of remote albums, driven by [controller]. Moving is a full screen and is not here. */
@Composable
fun RemoteDialogs(dialog: RemoteDialog?, controller: RemoteAlbumsController, serverName: (String) -> String) {
    val dismiss = controller::dismissDialog
    val save = stringResource(R.string.remote_albums_save)
    when (dialog) {
        null, is RemoteDialog.MoveMedia, is RemoteDialog.Statistics -> Unit
        is RemoteDialog.DeleteMedia ->
            RemoteDeleteDialog(dialog.refs.size, dialog.refs.singleOrNull()?.name, dismiss) { controller.delete(dialog.refs) }
        is RemoteDialog.DeleteFolder ->
            ConfirmDialog(
                title = stringResource(R.string.remote_albums_delete_folder_title, dialog.path.name),
                body = stringResource(R.string.remote_albums_delete_folder_body),
                confirm = stringResource(R.string.remote_albums_delete_from_server),
                destructive = true,
                onDismiss = dismiss,
            ) {
                controller.deleteFolder(dialog.connectionId, dialog.path)
            }
        is RemoteDialog.RenameMedia ->
            RemoteNameDialog(stringResource(R.string.remote_albums_rename_title), dialog.ref.name, save, true, dismiss, keepExtension = true) {
                controller.rename(dialog.ref, it)
            }
        is RemoteDialog.RenameFolder ->
            RemoteNameDialog(stringResource(R.string.remote_albums_rename_folder), dialog.path.name, save, true, dismiss) {
                controller.renameFolder(dialog.connectionId, dialog.path, it)
                controller.back()
            }
        is RemoteDialog.NewFolder ->
            RemoteNameDialog(
                stringResource(R.string.remote_albums_new_folder),
                "",
                stringResource(R.string.remote_albums_create),
                true,
                dismiss,
            ) {
                controller.createFolder(dialog.connectionId, dialog.parent, it)
            }
        is RemoteDialog.RenameAlbum ->
            RemoteNameDialog(stringResource(R.string.remote_albums_album_name), dialog.album.name, save, false, dismiss) {
                controller.renameAlbum(dialog.album, it)
            }
        is RemoteDialog.RemoveAlbum ->
            ConfirmDialog(
                title = stringResource(R.string.remote_albums_remove_title, dialog.album.name),
                body = stringResource(R.string.remote_albums_remove_body),
                confirm = stringResource(R.string.remote_albums_remove_confirm),
                onDismiss = dismiss,
            ) {
                controller.removeAlbum(dialog.album)
            }
        is RemoteDialog.AllowChanges ->
            ConfirmDialog(
                title = stringResource(R.string.remote_albums_allow_title),
                body = stringResource(R.string.remote_albums_allow_body),
                confirm = stringResource(R.string.remote_albums_allow_confirm),
                destructive = true,
                onDismiss = dismiss,
            ) {
                val connection = dialog.connectionId
                if (connection == null) controller.updateSettings { it.copy(allowChanges = true) }
                else controller.updateOverrides(connection) { it.copy(allowChanges = true) }
            }
        is RemoteDialog.LinkBlocked -> RemoteLinkBlockedDialog(dialog.name, dismiss)
        is RemoteDialog.Details -> RemoteDetailsDialog(dialog.media, serverName(dialog.media.ref.connectionId), dismiss)
    }
}

@Composable
fun RemoteDeleteDialog(count: Int, name: String?, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    ConfirmDialog(
        title =
            if (name != null) stringResource(R.string.remote_albums_delete_title_one, name)
            else pluralStringResource(R.plurals.remote_albums_delete_title, count, count),
        body = stringResource(R.string.remote_albums_delete_body),
        confirm = stringResource(R.string.remote_albums_delete_from_server),
        destructive = true,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )

@Composable
internal fun RemoteLinkBlockedDialog(name: String, onDismiss: () -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(GalleryIcons.LinkOff, null) },
        title = { Text(stringResource(R.string.remote_albums_link_blocked_title)) },
        text = { Text(stringResource(R.string.remote_albums_link_blocked_body, name)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.remote_albums_close)) } },
        modifier = Modifier.testTag("remote-link-blocked"),
    )

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = if (destructive) ({ Icon(GalleryIcons.Warning, null) }) else null,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("remote-confirm")) {
                Text(confirm, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.remote_albums_cancel)) } },
    )
}

/** [fileName] is true for names the server has to accept; the name of an album can be anything. */
@Composable
internal fun RemoteNameDialog(
    title: String,
    initial: String,
    confirm: String,
    fileName: Boolean,
    onDismiss: () -> Unit,
    keepExtension: Boolean = false,
    onConfirm: (String) -> Unit,
) {
    val extension = if (keepExtension) initial.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" } else ""
    val start = initial.removeSuffix(extension)
    var value by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val focus = remember { FocusRequester() }
    val name = value.text.trim()
    val refused = fileName && name.isNotEmpty() && RemoteFileChanges.safeName(name) != name
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = refused,
                suffix = if (extension.isEmpty()) null else ({ Text(extension) }),
                supportingText = if (refused) ({ Text(stringResource(R.string.remote_albums_name_refused)) }) else null,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("remote-name"),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name + extension) }, enabled = name.isNotEmpty() && !refused && name.length <= 120) {
                Text(confirm)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.remote_albums_cancel)) } },
    )
}

@Composable
private fun RemoteDetailsDialog(media: RemoteMedia, serverName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ref = media.ref
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ref.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DetailLine(stringResource(R.string.remote_albums_detail_server), serverName)
                DetailLine(stringResource(R.string.remote_albums_detail_folder), ref.path.parent.toString())
                DetailLine(stringResource(R.string.remote_albums_detail_size), Formatter.formatFileSize(context, ref.size))
                if (media.width > 0 && media.height > 0) {
                    DetailLine(stringResource(R.string.remote_albums_detail_dimensions), "${media.width} × ${media.height}")
                }
                if (ref.modifiedMillis > 0) {
                    val date = Date(ref.modifiedMillis)
                    DetailLine(
                        stringResource(R.string.remote_albums_detail_date),
                        "${DateFormat.getMediumDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}",
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.remote_albums_close)) } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** What is being sent, saved or changed, above whatever screen the user is on. */
@Composable
fun RemoteTransferCard(state: RemoteTransferState, onCancel: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val quiet = state.finished && state.problems.isEmpty() && state.renamed.isEmpty()
    LaunchedEffect(quiet) {
        if (quiet) {
            // Nothing to read after a file was only prepared or when the user stopped it.
            if (state.kind != RemoteTransferKind.Prepare && !state.cancelled) delay(3_500)
            onDismiss()
        }
    }
    if (quiet && (state.kind == RemoteTransferKind.Prepare || state.cancelled)) return
    Surface(
        modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp).testTag("remote-transfer"),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    transferTitle(state),
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.finished) {
                    IconButton(onClick = onDismiss) { Icon(GalleryIcons.Close, stringResource(R.string.remote_albums_close)) }
                } else {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.remote_albums_cancel)) }
                }
            }
            if (!state.finished) {
                Text(
                    if (state.count > 1) stringResource(R.string.remote_albums_transfer_item, state.index + 1, state.count, state.name)
                    else state.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                if (state.totalBytes > 0) {
                    GalleryProgressIndicator(
                        { (state.doneBytes.toFloat() / state.totalBytes).coerceIn(0f, 1f) },
                        Modifier.fillMaxWidth(),
                    )
                } else {
                    GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            state.renamed.take(MaxLines).forEach { (from, to) ->
                Text(stringResource(R.string.remote_albums_renamed, from, to), style = MaterialTheme.typography.bodySmall)
            }
            state.problems.take(MaxLines).forEach { (name, problem) ->
                Text(
                    "$name: ${problemText(problem)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            val more = maxOf(0, state.renamed.size - MaxLines) + maxOf(0, state.problems.size - MaxLines)
            if (more > 0) {
                Text(pluralStringResource(R.plurals.remote_albums_and_more, more, more), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private const val MaxLines = 3

@Composable
private fun transferTitle(state: RemoteTransferState): String {
    if (!state.finished) {
        return pluralStringResource(
            when (state.kind) {
                RemoteTransferKind.Upload -> R.plurals.remote_albums_uploading
                RemoteTransferKind.Download -> R.plurals.remote_albums_downloading
                RemoteTransferKind.Prepare -> R.plurals.remote_albums_preparing
                RemoteTransferKind.Move -> R.plurals.remote_albums_moving
                RemoteTransferKind.Delete -> R.plurals.remote_albums_deleting
            },
            state.count,
            state.count,
        )
    }
    if (state.cancelled) return stringResource(R.string.remote_albums_cancelled)
    if (state.succeeded == 0) return stringResource(R.string.remote_albums_none_done)
    return pluralStringResource(
        when (state.kind) {
            RemoteTransferKind.Upload -> R.plurals.remote_albums_uploaded
            RemoteTransferKind.Download, RemoteTransferKind.Prepare -> R.plurals.remote_albums_downloaded
            RemoteTransferKind.Move -> R.plurals.remote_albums_moved
            RemoteTransferKind.Delete -> R.plurals.remote_albums_deleted
        },
        state.succeeded,
        state.succeeded,
    )
}

/**
 * Over the small picture in the viewer while the full photo arrives, only a thin line, and not even that when it comes
 * at once; or the reason why it does not arrive. It takes the whole viewer.
 */
@Composable
fun RemoteOpeningNotice(opening: RemoteOpening, onRetry: () -> Unit, onOpenAnyway: () -> Unit, modifier: Modifier = Modifier) {
    val problem = opening.problem
    if (opening.uri != null && problem == null) return
    Box(modifier.fillMaxSize()) {
        if (problem == null) {
            var late by remember(opening.ref) { mutableStateOf(false) }
            LaunchedEffect(opening.ref) {
                delay(LineAfterMillis)
                late = true
            }
            if (late && opening.ref.kind == MediaKind.Image) {
                val share = if (opening.ref.size > 0) (opening.readBytes.toFloat() / opening.ref.size).coerceIn(0f, 1f) else 0f
                val label = stringResource(R.string.remote_view_opening)
                LinearProgressIndicator(
                    progress = { share },
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().fillMaxWidth().height(2.dp).testTag("remote-opening-line")
                        .semantics { contentDescription = label },
                    trackColor = Color.Transparent,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        } else {
            Surface(
                Modifier.align(Alignment.Center).widthIn(max = 480.dp).padding(16.dp).testTag("remote-opening"),
                shape = GalleryShapes.Card,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(problemText(problem), style = MaterialTheme.typography.bodyMedium)
                    val blocked = problem == RemoteProblem.NotAllowedOnNetwork
                    TextButton(onClick = if (blocked) onOpenAnyway else onRetry, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(if (blocked) R.string.remote_albums_open_anyway else retryText(problem)))
                    }
                }
            }
        }
    }
}

private const val LineAfterMillis = 600L
