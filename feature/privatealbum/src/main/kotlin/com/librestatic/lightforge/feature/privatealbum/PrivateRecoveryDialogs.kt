package com.librestatic.lightforge.feature.privatealbum

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator

/** Where to keep the recovery code. [code] is null while it is being prepared. */
@Composable
internal fun PrivateRecoverySaveDialog(
    code: String?,
    saved: Boolean,
    places: Set<PrivateRecoveryPlace>,
    savingTo: PrivateRecoveryPlace?,
    message: String?,
    onSaveToManager: () -> Unit,
    onSaveToFile: () -> Unit,
    onCopy: () -> Unit,
    onRetry: (() -> Unit)?,
    onClose: () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    RecoveryDialog(
        tag = "private-recovery-save",
        title = stringResource(R.string.private_recovery_title),
        onClose = onClose,
        confirmButton = {
            if (onRetry != null) TextButton(onClick = onRetry, modifier = Modifier.testTag("private-recovery-retry")) {
                Text(stringResource(R.string.private_index_retry))
            }
            else TextButton(onClick = onClose, modifier = Modifier.testTag("private-recovery-close")) {
                Text(stringResource(if (saved) R.string.private_recovery_done else R.string.private_recovery_later))
            }
        },
        dismissButton = if (onRetry != null) ({
            TextButton(onClick = onClose) { Text(stringResource(R.string.private_cancel)) }
        }) else null,
    ) {
        Text(stringResource(R.string.private_recovery_body))
        // Each place says by itself that it has the code; this is for a code whose place is not known.
        RecoveryMessage(message ?: if (saved && places.isEmpty()) stringResource(R.string.private_recovery_saved) else null, error = message != null)
        if (code == null) {
            if (onRetry == null) GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth().testTag("private-recovery-progress"))
        } else Column {
            RecoveryPlaceOption(
                PrivateRecoveryPlace.Manager, places, savingTo, GalleryIcons.User,
                R.string.private_recovery_manager, R.string.private_recovery_manager_body, R.string.private_recovery_manager_saved,
                "private-recovery-manager", onSaveToManager,
            )
            RecoveryPlaceOption(
                PrivateRecoveryPlace.File, places, savingTo, GalleryIcons.Description,
                R.string.private_recovery_file, R.string.private_recovery_file_body, R.string.private_recovery_file_saved,
                "private-recovery-file", onSaveToFile,
            )
            if (!visible) RecoveryOption(GalleryIcons.Visibility, R.string.private_recovery_show, R.string.private_recovery_show_body, "private-recovery-show") { visible = true }
            else Surface(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        code.split('-').chunked(2).joinToString("\n") { it.joinToString("-") },
                        Modifier.weight(1f).testTag("private-recovery-code"),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(onClick = onCopy, modifier = Modifier.testTag("private-recovery-copy")) {
                        Icon(GalleryIcons.ContentCopy, contentDescription = stringResource(R.string.private_recovery_copy))
                    }
                }
            }
        }
    }
}

/** How to bring the recovery code back to open a lost album. */
@Composable
internal fun PrivateRecoveryOpenDialog(
    message: String?,
    typing: Boolean,
    text: String,
    onTyping: (Boolean) -> Unit,
    onText: (String) -> Unit,
    onFindInManager: () -> Unit,
    onChooseFile: () -> Unit,
    onCode: (String) -> Unit,
    onClose: () -> Unit,
    searching: Boolean = false,
) {
    RecoveryDialog(
        tag = "private-recovery-open",
        title = stringResource(R.string.private_recovery_open_title),
        onClose = onClose,
        confirmButton = {
            if (typing) TextButton(onClick = { onCode(text) }, enabled = text.isNotBlank(), modifier = Modifier.testTag("private-recovery-use")) {
                Text(stringResource(R.string.private_recovery_open))
            }
            else TextButton(onClick = onClose) { Text(stringResource(R.string.private_cancel)) }
        },
        dismissButton = if (typing) ({
            TextButton(onClick = { onTyping(false) }) { Text(stringResource(R.string.private_back)) }
        }) else null,
    ) {
        Text(stringResource(if (typing) R.string.private_recovery_type_body else R.string.private_recovery_open_body))
        RecoveryMessage(message, error = true)
        if (typing) OutlinedTextField(
            value = text,
            // Room for a whole saved note, in case that is what gets pasted.
            onValueChange = { onText(it.take(2000)) },
            label = { Text(stringResource(R.string.private_recovery_title)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onCode(text) }),
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().testTag("private-recovery-text"),
        )
        else Column {
            RecoveryOption(
                GalleryIcons.User, R.string.private_recovery_find_manager,
                if (searching) R.string.private_recovery_searching else R.string.private_recovery_find_manager_body,
                "private-recovery-find-manager", enabled = !searching, working = searching, onClick = onFindInManager,
            )
            RecoveryOption(GalleryIcons.Description, R.string.private_recovery_find_file, R.string.private_recovery_find_file_body, "private-recovery-find-file", enabled = !searching, onClick = onChooseFile)
            RecoveryOption(GalleryIcons.Keyboard, R.string.private_recovery_type, null, "private-recovery-type", enabled = !searching) { onTyping(true) }
        }
    }
}

/** Stays above the album until the person keeps the code somewhere or chooses not to. */
@Composable
internal fun PrivateRecoveryReminder(onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onOpen,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("private-recovery-reminder"),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(stringResource(R.string.private_recovery_reminder_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.private_recovery_reminder_body), style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("private-recovery-reminder-dismiss")) {
                Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.private_recovery_reminder_dismiss))
            }
        }
    }
}

/** Changes once the place has the code, because the password manager may answer without showing anything. */
@Composable
private fun RecoveryPlaceOption(
    place: PrivateRecoveryPlace, places: Set<PrivateRecoveryPlace>, savingTo: PrivateRecoveryPlace?,
    icon: ImageVector, title: Int, body: Int, savedTitle: Int, tag: String, onClick: () -> Unit,
) {
    val done = place in places
    val working = savingTo == place
    RecoveryOption(
        icon = if (done) GalleryIcons.CheckCircle else icon,
        title = if (done && !working) savedTitle else title,
        body = if (working) R.string.private_recovery_saving else if (done) R.string.private_recovery_save_again else body,
        tag = tag,
        done = done && !working,
        working = working,
        enabled = savingTo == null,
        onClick = onClick,
    )
}

@Composable
private fun RecoveryOption(
    icon: ImageVector, title: Int, body: Int?, tag: String,
    done: Boolean = false, working: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (done) colors.primaryContainer else Color.Transparent, label = "recoveryOption")
    val content = if (done) colors.onPrimaryContainer else colors.onSurface
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = body?.let { { Text(stringResource(it)) } },
        leadingContent = {
            if (working) GalleryLoadingIndicator(Modifier.size(24.dp)) else Icon(icon, contentDescription = null)
        },
        colors = ListItemDefaults.colors(
            containerColor = container,
            headlineColor = content,
            leadingIconColor = if (done) content else colors.onSurfaceVariant,
            supportingColor = if (done) content else colors.onSurfaceVariant,
        ),
        modifier = Modifier.padding(vertical = 2.dp).clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag).semantics { if (done || working) liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun RecoveryMessage(message: String?, error: Boolean) {
    if (message == null) return
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (error) colors.errorContainer else colors.primaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onPrimaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(message, Modifier.fillMaxWidth().padding(12.dp).testTag("private-recovery-message").semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun RecoveryDialog(
    tag: String,
    title: String,
    onClose: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)?,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) = AlertDialog(
    onDismissRequest = onClose,
    modifier = Modifier.testTag(tag).semantics { testTagsAsResourceId = true },
    properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    title = { Text(title) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) },
    confirmButton = confirmButton,
    dismissButton = dismissButton,
)
