package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import com.librestatic.lightforge.feature.photoeditor.LocalPhotoFreeMove
import com.librestatic.lightforge.feature.photoeditor.LocalPhotoSaveInBackground
import com.librestatic.lightforge.feature.photoeditor.PhotoFreeMove
import com.librestatic.lightforge.feature.photos.LocalPendingEditorSaves

/**
 * Lets the photo editor leave a save in the background and the Photos grid draw the placeholder tiles of edited copies still being saved in the background. The state
 * itself is handed down unread, so only the placeholder tiles recompose when progress moves. Wired here, outside
 * [ProductionGalleryApp], which is at its size limit.
 */
@Composable
internal fun PendingEditorSavesScope(viewModel: GalleryViewModel, content: @Composable () -> Unit) {
    val exportSlot = rememberViewerExportSlot()
    CompositionLocalProvider(
        LocalViewerExportSlot provides exportSlot,
        LocalPendingEditorSaves provides viewModel.pendingEditorSaves.collectAsState(),
        LocalPhotoSaveInBackground provides viewModel::continuePhotoSaveInBackground,
        LocalPhotoFreeMove provides rememberPhotoFreeMove(viewModel),
        com.librestatic.lightforge.feature.collage.LocalCreationExportHost provides viewModel.creationRuns,
        com.librestatic.lightforge.feature.videoeditor.LocalMemoryVideoExportHost provides viewModel.creationRuns,
        com.librestatic.lightforge.feature.viewer.LocalViewerStatus provides { ViewerWorkStatus(viewModel, exportSlot) },
        content = content,
    )
}

/** The editor's own switch for the "Move the photo freely while editing" setting. */
@Composable
private fun rememberPhotoFreeMove(viewModel: GalleryViewModel): PhotoFreeMove {
    val settings = viewModel.gallerySettings.collectAsState()
    return remember(viewModel, settings) {
        PhotoFreeMove(derivedStateOf { settings.value.gestures.movePhotoPastEdges }) { enabled ->
            viewModel.updateGallerySettings { it.copy(gestures = it.gestures.copy(movePhotoPastEdges = enabled)) }
        }
    }
}
