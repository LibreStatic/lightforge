package com.librestatic.lightforge

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * The actions of a selection that only reach the files of the device. While something of a server is selected too, each
 * one says first how many items it is for and how many it leaves alone.
 */
internal class DeviceOnlyActions(private val places: SelectionPlaces, private val ask: (Question) -> Unit) {
    class Question(val label: String, val trash: Boolean, val action: () -> Unit)

    fun ask(label: String, trash: Boolean = false, action: () -> Unit): () -> Unit =
        if (places.onServers == 0) action else ({ ask(Question(label, trash, action)) })
}

@Composable
internal fun rememberDeviceOnlyActions(places: SelectionPlaces): DeviceOnlyActions {
    var question by remember { mutableStateOf<DeviceOnlyActions.Question?>(null) }
    // The question was about another selection.
    LaunchedEffect(places) { question = null }
    question?.let { asked ->
        AlertDialog(
            onDismissRequest = { question = null },
            title = { Text(asked.label) },
            text = {
                val here = if (asked.trash) R.plurals.selection_mixed_trash else R.plurals.selection_mixed_action
                Text(
                    pluralStringResource(here, places.onDevice, places.onDevice) + " " +
                        pluralStringResource(R.plurals.selection_mixed_servers, places.onServers, places.onServers),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        question = null
                        asked.action()
                    },
                    modifier = Modifier.testTag("selection-mixed-confirm"),
                ) { Text(asked.label) }
            },
            dismissButton = { TextButton(onClick = { question = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    return remember(places) { DeviceOnlyActions(places) { question = it } }
}
