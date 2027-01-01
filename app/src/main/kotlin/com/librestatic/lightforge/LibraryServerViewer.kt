package com.librestatic.lightforge

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.remotealbums.RemoteDialogs
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.RemoteTransferCard
import com.librestatic.lightforge.feature.viewer.PhotoLoadState

/** A photo of a server between the ones of the device. */
internal class LibraryServerItem(
    val source: ViewerItemSource,
    /** Null for a video, and while the small picture is not here either. */
    val photo: PhotoLoadState?,
    /** Over the viewer: what is being copied, the questions about the file, and the moving part of a photo. */
    val overlay: @Composable () -> Unit,
)

/**
 * The server's side of the viewer that is opened from Photos. It works like the one of a server's folder, with the same
 * rules for each network; the pager, the strip and going back stay the ones of Photos.
 */
@Composable
internal fun rememberLibraryServerItem(media: TimelineMedia, gallery: GalleryViewModel, showDetails: Boolean, onBack: () -> Unit): LibraryServerItem {
    val model = rememberRemoteAlbumsViewModel()
    // Null until it is found, and for good when its album was taken out of Photos meanwhile.
    val ref by produceState<RemoteMediaRef?>(null, media.key, media.displayName) { value = gallery.serverRef(media.key) }
    val data by model.controller.data.collectAsState()
    val found = ref
    val known = data
    if (found == null || known == null) {
        return LibraryServerItem(
            ViewerItemSource(
                address = null,
                positions = NoPositions,
                actions = { serverMarks(gallery, media, onBack) },
                details = {},
            ),
            photo = null,
            overlay = {},
        )
    }
    val controller = model.controller
    val opening by controller.opening.collectAsState()
    DisposableEffect(found) {
        controller.openOriginal(found, anyNetwork = false)
        onDispose { controller.closeOriginal(found) }
    }
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(found) { controller.deleted.collect { gone -> if (found in gone) back() } }
    val address: Uri? = opening?.takeIf { it.ref == found }?.uri
    var motion by remember(found) { mutableStateOf(false) }
    return LibraryServerItem(
        rememberServerViewerSource(
            model = model,
            gallery = gallery,
            media = remember(found, address) { model.engine.tiles.media(found) },
            address = address,
            allowChanges = known.settingsFor(found.connectionId).allowChanges,
            showDetails = showDetails,
            library = media,
            // The slideshow of Photos reads the files of the device only.
            onSlideshow = null,
            onMotionPhoto = { motion = true },
            onArchived = onBack,
        ),
        photo = rememberServerPhoto(model, found, address),
        overlay = {
            RemoteEvents(model)
            val dialog by controller.dialog.collectAsState()
            val transfer by model.engine.transfers.state.collectAsState()
            val connections by controller.connections.collectAsState()
            LaunchedEffect(Unit) { controller.refreshConnections() }
            if (motion && address != null) {
                BackHandler { motion = false }
                ServerMotionPhoto(address, onBack = { motion = false })
            }
            transfer?.let {
                Box(Modifier.fillMaxSize()) {
                    RemoteTransferCard(
                        it,
                        onCancel = model.engine.transfers::cancel,
                        onDismiss = model.engine.transfers::dismiss,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                    )
                }
            }
            RemoteDialogs(dialog, controller) { id -> connections.firstOrNull { it.id == id }?.name.orEmpty() }
        },
    )
}

private object NoPositions : ViewerPositions {
    override suspend fun saved() = 0L

    override fun save(positionMillis: Long, durationMillis: Long) = Unit
}
