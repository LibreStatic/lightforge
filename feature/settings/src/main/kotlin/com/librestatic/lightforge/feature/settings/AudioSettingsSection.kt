package com.librestatic.lightforge.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.preferences.AudioSettings

/** What is shown of the audio of the device and of the servers, and what a tap on a file does. */
@Composable
internal fun AudioSection(
    audio: AudioSettings,
    onChange: ((AudioSettings) -> AudioSettings) -> Unit,
) {
    var choosingKinds by rememberSaveable { mutableStateOf(false) }
    SettingsCard(stringResource(R.string.settings_card_audio)) {
        val kinds = AudioKind.entries.filter { it in audio.kinds }.map { stringResource(it.label()) }
        SettingsValueRow(
            stringResource(R.string.portable_audio_kinds),
            kinds.joinToString(),
            modifier = Modifier.testTag("audio_kinds_row"),
            onClick = { choosingKinds = true },
        )
        SettingsSwitchRow(
            stringResource(R.string.portable_audio_mixed),
            audio.mixIntoLibrary,
            Modifier.testTag("audio_mix_row"),
            supporting = stringResource(R.string.settings_audio_mixed_summary),
        ) { on -> onChange { it.copy(mixIntoLibrary = on) } }
        SettingsSwitchRow(
            stringResource(R.string.portable_audio_queue_folder),
            audio.queueFolder,
            Modifier.testTag("audio_queue_folder_row"),
            supporting = stringResource(R.string.settings_audio_queue_folder_summary),
        ) { on -> onChange { it.copy(queueFolder = on) } }
    }
    if (choosingKinds) AudioKindsDialog(audio.kinds, onChange) { choosingKinds = false }
}

@Composable
private fun AudioKindsDialog(chosen: Set<AudioKind>, onChange: ((AudioSettings) -> AudioSettings) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = Modifier.testTag("audio_kinds_dialog"),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.portable_audio_kinds)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AudioKind.entries.forEach { kind ->
                    val on = kind in chosen
                    // At least one stays: without any there would be no audio to show.
                    val enabled = !on || chosen.size > 1
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(on, enabled, Role.Checkbox) { now -> onChange { it.copy(kinds = it.kinds.with(kind, now)) } }
                            .testTag("audio_kind_${kind.key}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, null, enabled = enabled)
                        Text(stringResource(kind.label()), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.settings_audio_kinds_done)) } },
    )
}

/** The last one cannot be taken out. */
internal fun Set<AudioKind>.with(kind: AudioKind, shown: Boolean): Set<AudioKind> =
    (if (shown) this + kind else this - kind).ifEmpty { this }
