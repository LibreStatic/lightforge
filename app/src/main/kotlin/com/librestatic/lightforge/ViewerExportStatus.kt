package com.librestatic.lightforge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/** Where [ProductionGalleryApp] leaves its video export card for the viewer to draw. */
internal class ViewerExportSlot {
    var card by mutableStateOf<(@Composable () -> Unit)?>(null)
}

internal val LocalViewerExportSlot = staticCompositionLocalOf { ViewerExportSlot() }

/**
 * Draws the video export [card] here or, with the viewer open, hands it to the viewer, which has a place for it
 * away from its photo strip and its actions.
 */
@Composable
internal fun ExportStatusPlace(inViewer: Boolean, card: @Composable () -> Unit) {
    if (!inViewer) {
        card()
        return
    }
    val slot = LocalViewerExportSlot.current
    val latest by rememberUpdatedState(card)
    DisposableEffect(slot) {
        slot.card = { latest() }
        onDispose { slot.card = null }
    }
}

/** Everything the viewer says about work going on elsewhere. */
@Composable
internal fun ViewerWorkStatus(viewModel: GalleryViewModel, slot: ViewerExportSlot) {
    Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
        BackgroundWorkStatus(viewModel)
        slot.card?.invoke()
    }
}

@Composable
internal fun rememberViewerExportSlot(): ViewerExportSlot = remember { ViewerExportSlot() }
