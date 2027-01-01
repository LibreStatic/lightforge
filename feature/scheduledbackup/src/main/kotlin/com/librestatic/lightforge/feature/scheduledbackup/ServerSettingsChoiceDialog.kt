package com.librestatic.lightforge.feature.scheduledbackup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryShapes

/** Which of the settings files of a server to bring back. [choices] is null while they are being read. */
@Composable
fun ServerSettingsChoiceDialog(
    choices: List<ServerSettingsChoice>?,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
    now: Long = System.currentTimeMillis(),
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("server-settings-choice"),
        title = { Text(stringResource(R.string.server_settings_choose)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (choices == null) {
                    Text(stringResource(R.string.server_reading))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.server_settings_choose_body))
                    choices.forEach { choice -> Choice(choice, now) { onChoose(choice.file.name) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.server_cancel)) } },
    )
}

@Composable
private fun Choice(choice: ServerSettingsChoice, now: Long, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("server-settings-${choice.file.name}"),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(momentText(choice.file.modifiedMillis, now), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    if (choice.file.fromThisPhone) R.string.server_settings_this_phone
                    else R.string.server_settings_other_phone,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                listOf(
                    pluralStringResource(R.plurals.server_settings_servers, choice.servers, choice.servers),
                    pluralStringResource(R.plurals.server_settings_albums, choice.albums, choice.albums),
                    pluralStringResource(R.plurals.server_settings_favorites, choice.favorites, choice.favorites),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
