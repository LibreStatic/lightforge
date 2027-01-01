package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** What the file holds, before anything is restored, with the permission to change files left to the person. */
@Composable
fun RemoteRestorePreviewDialog(
    preview: RemoteRestorePreview,
    onRestore: (RemoteRestoreChoices) -> Unit,
    onCancel: () -> Unit,
) {
    var refused by rememberSaveable(stateSaver = listSaver({ it.toList() }, { it.toSet() })) { mutableStateOf(emptySet<String>()) }
    var everywhere by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("remote-restore-preview"),
        title = { Text(stringResource(R.string.remote_restore_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.remote_restore_no_secrets))
                if (preview.allowsChangesEverywhere) {
                    Permission(
                        stringResource(R.string.remote_restore_allow_everywhere),
                        everywhere,
                        "everywhere",
                    ) { everywhere = it }
                }
                preview.servers.forEach { server ->
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(server.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.remote_restore_address, server.address, server.username),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (server.albums.isNotEmpty())
                            Text(stringResource(R.string.remote_restore_albums, server.albums.joinToString()))
                        if (server.alreadyHere) Text(stringResource(R.string.remote_restore_joined))
                        if (server.unprotected) Text(stringResource(R.string.remote_restore_unprotected))
                        if (server.allowsChanges)
                            Permission(stringResource(R.string.remote_restore_allow), server.id !in refused, server.id) { kept ->
                                refused = if (kept) refused - server.id else refused + server.id
                            }
                    }
                }
                Notes(preview.notes)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onRestore(
                        RemoteRestoreChoices(
                            preview.servers.map { it.id }.filterTo(HashSet()) { it !in refused },
                            everywhere,
                        )
                    )
                },
                modifier = Modifier.testTag("remote-restore-confirm"),
            ) {
                Text(stringResource(R.string.remote_restore_confirm))
            }
        },
        dismissButton = { TextButton(onCancel) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun Permission(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).testTag("remote-restore-allow-$tag"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.remote_restore_allow_what), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** What was added, and the list of what could not be done. */
@Composable
fun RemoteRestoreSummaryDialog(summary: RemoteRestoreSummary, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.testTag("remote-restore-summary"),
        title = { Text(stringResource(R.string.remote_restore_done)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.remote_restore_added, summary.servers, summary.albums))
                Notes(summary.notes)
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.remote_restore_close)) } },
    )
}

@Composable
private fun Notes(notes: List<RemoteRestoreNote>) {
    if (notes.isEmpty()) return
    HorizontalDivider()
    Text(
        stringResource(R.string.remote_restore_check),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
    notes.forEach { Text(noteText(it), Modifier.testTag("remote-restore-note-${it.kind}")) }
}

@Composable
internal fun noteText(note: RemoteRestoreNote): String {
    fun or(fallback: Int) = note.name.ifEmpty { null } to fallback
    val (given, fallback) =
        when (note.kind) {
            RemoteRestoreNote.Kind.DamagedServer -> or(R.string.remote_restore_a_server)
            RemoteRestoreNote.Kind.DamagedAlbum -> or(R.string.remote_restore_an_album)
            else -> or(R.string.remote_restore_general)
        }
    val name = given ?: stringResource(fallback)
    return when (note.kind) {
        RemoteRestoreNote.Kind.Damaged -> stringResource(R.string.remote_restore_note_damaged)
        RemoteRestoreNote.Kind.DamagedServer -> stringResource(R.string.remote_restore_note_damaged_server, name)
        RemoteRestoreNote.Kind.DamagedAlbum -> stringResource(R.string.remote_restore_note_damaged_album, name)
        RemoteRestoreNote.Kind.UnknownServerType -> stringResource(R.string.remote_restore_note_unknown_server, name)
        RemoteRestoreNote.Kind.UnknownOption -> stringResource(R.string.remote_restore_note_unknown_option, name)
        RemoteRestoreNote.Kind.AlbumWithoutServer -> stringResource(R.string.remote_restore_note_no_server, name)
        RemoteRestoreNote.Kind.AlbumOutsideFolder -> stringResource(R.string.remote_restore_note_outside, name)
        RemoteRestoreNote.Kind.TooManyServers ->
            pluralStringResource(R.plurals.remote_restore_note_many_servers, note.count, note.count)
        RemoteRestoreNote.Kind.TooManyAlbums ->
            pluralStringResource(R.plurals.remote_restore_note_many_albums, note.count, note.count)
        RemoteRestoreNote.Kind.NotInBackup ->
            pluralStringResource(R.plurals.remote_restore_note_not_saved, note.count, note.count)
        RemoteRestoreNote.Kind.ServerAlreadyHere -> stringResource(R.string.remote_restore_note_server_here, name)
        RemoteRestoreNote.Kind.AlbumAlreadyHere -> stringResource(R.string.remote_restore_note_album_here, name)
        RemoteRestoreNote.Kind.IdentityKept -> stringResource(R.string.remote_restore_note_identity, name)
        RemoteRestoreNote.Kind.ServerNotAdded -> stringResource(R.string.remote_restore_note_not_added, name)
        RemoteRestoreNote.Kind.PasswordNeeded -> stringResource(R.string.remote_restore_note_password, name)
        RemoteRestoreNote.Kind.KeyNeeded -> stringResource(R.string.remote_restore_note_key, name)
    }
}

/** What a server asks for: a key file is named as such, not as a password. */
internal fun secretNeededText(keyFile: Boolean): Int =
    if (keyFile) R.string.remote_restore_choose_key else R.string.remote_restore_check_password

/** The words shown on an album that came from a backup and has something wrong; null when there is nothing. */
@Composable
fun albumCheckText(check: RemoteAlbumCheck?, keyFile: Boolean = false): String? =
    when (check) {
        null, RemoteAlbumCheck.Pending -> null
        RemoteAlbumCheck.FolderMissing -> stringResource(R.string.remote_restore_check_missing)
        RemoteAlbumCheck.NoAccess -> stringResource(R.string.remote_restore_check_denied)
        RemoteAlbumCheck.NoAnswer -> stringResource(R.string.remote_restore_check_no_answer)
        RemoteAlbumCheck.PasswordNeeded -> stringResource(secretNeededText(keyFile))
    }

/**
 * Asks for what a restored server is missing: its password, or its key file and passphrase. [onPickKey] opens the
 * file chooser; [keyName] is what was chosen.
 */
@Composable
fun RemoteSecretDialog(
    server: String,
    username: String,
    needsKey: Boolean,
    keyName: String?,
    onPickKey: () -> Unit,
    onSave: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    // Not saved with the screen: it must not be written anywhere.
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("remote-secret"),
        title = { Text(stringResource(secretNeededText(needsKey))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.remote_restore_secret_for, server, username))
                if (needsKey) {
                    OutlinedButton(onPickKey, Modifier.testTag("remote-secret-key")) {
                        Text(keyName ?: stringResource(R.string.remote_restore_choose_key))
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("remote-secret-password"),
                    label = {
                        Text(stringResource(if (needsKey) R.string.remote_restore_passphrase else R.string.remote_restore_password))
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(text.toCharArray()) },
                enabled = if (needsKey) keyName != null else text.isNotEmpty(),
                modifier = Modifier.testTag("remote-secret-save"),
            ) {
                Text(stringResource(R.string.remote_restore_save))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.remote_restore_later)) } },
    )
}
