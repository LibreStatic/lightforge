package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.model.TimelineMedia

/**
 * The viewer's "Move to private album": the picker needs an unlocked session and an album that is set up,
 * so the item waits here.
 */
@Stable
internal class PrivatePendingImport {
    var item by mutableStateOf<TimelineMedia?>(null)

    /** The private album is set up and none of its setup screens is open. */
    var albumReady by mutableStateOf(false)
}

@Composable
internal fun rememberPrivatePendingImport() = remember { PrivatePendingImport() }

/** Kept outside the app's root composable, which is near the method size limit. */
@Composable
internal fun PrivatePendingImportEffect(
    pending: PrivatePendingImport,
    onPrivateAlbum: Boolean,
    unlocked: Boolean,
    hasAccess: () -> Boolean,
    onOpenPicker: (TimelineMedia) -> Unit,
) {
    LaunchedEffect(unlocked, onPrivateAlbum, pending.item, pending.albumReady) {
        val item = pending.item ?: return@LaunchedEffect
        when (privatePendingImportStep(onPrivateAlbum, unlocked && hasAccess(), pending.albumReady)) {
            PrivatePendingImportStep.Drop -> pending.item = null
            PrivatePendingImportStep.OpenPicker -> {
                pending.item = null
                onOpenPicker(item)
            }
            PrivatePendingImportStep.Wait -> Unit
        }
    }
}

internal enum class PrivatePendingImportStep { Drop, Wait, OpenPicker }

/** What to do with the item the viewer sent to the private album. */
internal fun privatePendingImportStep(onPrivateAlbum: Boolean, unlocked: Boolean, albumReady: Boolean): PrivatePendingImportStep = when {
    !onPrivateAlbum -> PrivatePendingImportStep.Drop
    // The add needs an album that is set up, and the setup screens must not be replaced by the picker.
    unlocked && albumReady -> PrivatePendingImportStep.OpenPicker
    else -> PrivatePendingImportStep.Wait
}
