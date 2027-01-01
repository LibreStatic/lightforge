package com.librestatic.lightforge.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.preferences.NavigationPanelScroll
import com.librestatic.lightforge.core.preferences.NavigationPanelSettings
import com.librestatic.lightforge.core.preferences.NavigationPanelSide

private enum class PanelChoice { Side, Scroll, Idle }

/** Where the floating navigation panel sits and when it makes room. */
@Composable
internal fun NavigationPanelSection(
    panel: NavigationPanelSettings,
    onChange: ((NavigationPanelSettings) -> NavigationPanelSettings) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf<PanelChoice?>(null) }
    SettingsCard(stringResource(R.string.navigation_panel_title)) {
        SettingsValueRow(
            stringResource(R.string.navigation_panel_side),
            stringResource(panel.side.label()),
            modifier = Modifier.testTag("panel_side_row"),
            onClick = { choosing = PanelChoice.Side },
        )
        SettingsSwitchRow(
            stringResource(R.string.navigation_panel_names_start),
            panel.namesAtStart,
            Modifier.testTag("panel_names_start_row"),
        ) { on -> onChange { it.copy(namesAtStart = on) } }
        SettingsSwitchRow(
            stringResource(R.string.navigation_panel_names_change),
            panel.namesOnChange,
            Modifier.testTag("panel_names_change_row"),
        ) { on -> onChange { it.copy(namesOnChange = on) } }
        SettingsValueRow(
            stringResource(R.string.navigation_panel_scroll),
            stringResource(panel.onScroll.label()),
            modifier = Modifier.testTag("panel_scroll_row"),
            onClick = { choosing = PanelChoice.Scroll },
        )
        SettingsSwitchRow(
            stringResource(R.string.navigation_panel_idle),
            panel.dimWhenIdle,
            Modifier.testTag("panel_idle_row"),
            supporting = stringResource(R.string.navigation_panel_idle_summary),
        ) { on -> onChange { it.copy(dimWhenIdle = on) } }
        if (panel.dimWhenIdle) {
            SettingsValueRow(
                stringResource(R.string.navigation_panel_idle_after),
                pluralStringResource(R.plurals.navigation_panel_seconds, panel.idleSeconds, panel.idleSeconds),
                modifier = Modifier.testTag("panel_idle_after_row"),
                onClick = { choosing = PanelChoice.Idle },
            )
        }
    }
    val dismiss = { choosing = null }
    when (choosing) {
        PanelChoice.Side -> SettingsSingleChoiceDialog(
            stringResource(R.string.navigation_panel_side),
            NavigationPanelSide.entries.map { it.label() },
            panel.side.ordinal,
            NavigationPanelSide.entries.map { "panel_side_" + it.name },
            dismiss,
        ) { index -> dismiss(); onChange { it.copy(side = NavigationPanelSide.entries[index]) } }
        PanelChoice.Scroll -> SettingsSingleChoiceDialog(
            stringResource(R.string.navigation_panel_scroll),
            NavigationPanelScroll.entries.map { it.label() },
            panel.onScroll.ordinal,
            NavigationPanelScroll.entries.map { "panel_scroll_" + it.name },
            dismiss,
        ) { index -> dismiss(); onChange { it.copy(onScroll = NavigationPanelScroll.entries[index]) } }
        PanelChoice.Idle -> SecondsDialog(panel.idleSeconds, dismiss) { chosen ->
            dismiss()
            onChange { it.copy(idleSeconds = chosen) }
        }
        null -> Unit
    }
}

@Composable
private fun SecondsDialog(selected: Int, onDismiss: () -> Unit, onChosen: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.navigation_panel_idle_after)) },
        text = {
            Column {
                NavigationPanelSettings.IdleSeconds.forEach { seconds ->
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = seconds == selected, role = Role.RadioButton) { onChosen(seconds) }
                            .testTag("panel_idle_$seconds"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = seconds == selected, onClick = null)
                        Text(
                            pluralStringResource(R.plurals.navigation_panel_seconds, seconds, seconds),
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

internal fun NavigationPanelSide.label(): Int = when (this) {
    NavigationPanelSide.Right -> R.string.navigation_panel_side_right
    NavigationPanelSide.Left -> R.string.navigation_panel_side_left
}

private fun NavigationPanelScroll.label(): Int = when (this) {
    NavigationPanelScroll.Hide -> R.string.navigation_panel_scroll_hide
    NavigationPanelScroll.Dim -> R.string.navigation_panel_scroll_dim
    NavigationPanelScroll.Keep -> R.string.navigation_panel_scroll_keep
}
