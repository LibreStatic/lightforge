package com.librestatic.lightforge

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.designsystem.GalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.shared.FaceToFaceViewer
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowHost
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowItem
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowOptionsSheet
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowSlide
import com.librestatic.lightforge.feature.viewer.R as ViewerR

/** Where a slideshow takes its items from; the entry points describe it, the view model resolves it. */
internal sealed interface SlideshowSource {
    /** The item open in the viewer; [fallback] is the viewer's loaded window, used when its query cannot be walked. */
    data class Viewer(val current: TimelineMedia, val fallback: List<TimelineMedia>) : SlideshowSource

    data class Album(val album: AlbumSummary, val filter: AlbumMediaFilter, val sort: AlbumSort) : SlideshowSource

    data object Selection : SlideshowSource
}

/**
 * A slideshow from [source]: the options sheet first, then the full-screen slideshow. Closing it
 * through [onExit] leaves the app where it was; from the viewer the last item shown becomes the
 * one the viewer shows.
 */
@Composable
internal fun SlideshowOverlay(
    source: SlideshowSource,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    thumbnailLoader: ThumbnailLoader?,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val gallerySettings by viewModel.gallerySettings.collectAsState()
    val settings = gallerySettings.slideshow
    var started by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<TimelineMedia>?>(null) }

    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        items = viewModel.slideshowItems(source)
    }
    val loaded = items
    val emptyMessage = stringResource(ViewerR.string.slideshow_empty)
    LaunchedEffect(loaded) {
        if (loaded != null && loaded.isEmpty()) {
            Toast.makeText(context, emptyMessage, Toast.LENGTH_SHORT).show()
            onExit()
        }
    }
    val updateSettings = { next: com.librestatic.lightforge.core.preferences.SlideshowSettings ->
        viewModel.updateGallerySettings { it.copy(slideshow = next) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (loaded != null && loaded.isNotEmpty()) {
            RunningSlideshow(
                source = source,
                media = loaded,
                viewModel = viewModel,
                adaptiveInfo = adaptiveInfo,
                thumbnailLoader = thumbnailLoader,
                settings = settings,
                startVideosMuted = gallerySettings.playback.startVideosMuted,
                optionsOpen = showOptions,
                onOptions = { showOptions = true },
                onExit = { lastShown ->
                    if (source is SlideshowSource.Viewer && lastShown != null) {
                        loaded.firstOrNull { it.viewerId == lastShown }?.let(viewModel::selectViewerMedia)
                    }
                    onExit()
                },
            )
        } else if (started) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        if (showOptions) {
            SlideshowOptionsSheet(
                settings = settings,
                onSettingsChange = updateSettings,
                onDismiss = {
                    showOptions = false
                    if (!started) onExit()
                },
                onStart = if (started) null else ({
                    started = true
                    showOptions = false
                }),
            )
        }
    }
}

@Composable
private fun RunningSlideshow(
    source: SlideshowSource,
    media: List<TimelineMedia>,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    thumbnailLoader: ThumbnailLoader?,
    settings: com.librestatic.lightforge.core.preferences.SlideshowSettings,
    startVideosMuted: Boolean,
    optionsOpen: Boolean,
    onOptions: () -> Unit,
    onExit: (String?) -> Unit,
) {
    val items = remember(media) { media.map { SlideshowItem(it, viewModel.mediaUri(it)) } }
    val startId = (source as? SlideshowSource.Viewer)?.current?.viewerId
    var shown by remember { mutableStateOf<SlideshowSlide?>(null) }
    var shownVideo by remember { mutableStateOf<VideoViewerController?>(null) }
    val current = shown
    // Mirroring is opt-in; the shared-view machinery (outer display, face to face) only runs when it is on.
    val sharedView = if (settings.mirrorToSharedView && current != null) {
        rememberSharedViewState(
            media = current.item.media,
            photoState = current.photo,
            videoController = shownVideo,
            thumbnailLoader = thumbnailLoader,
            appearance = viewModel.gallerySettings.collectAsState().value.appearance,
            trashContext = false,
            adaptiveInfo = adaptiveInfo,
        )
    } else null
    val hasShared = sharedView != null
    var mirrorStarted by remember { mutableStateOf(false) }
    LaunchedEffect(hasShared) {
        if (sharedView == null || mirrorStarted) return@LaunchedEffect
        mirrorStarted = true
        (sharedView.onShowOnOuterDisplay ?: sharedView.onFaceToFace)?.invoke()
    }
    val stopOuter = sharedView?.onStopOuterDisplay
    DisposableEffect(mirrorStarted) {
        onDispose { if (mirrorStarted) stopOuter?.invoke() }
    }
    val faceToFace: (@Composable (SlideshowSlide, VideoViewerController?) -> Unit)? =
        if (sharedView?.faceToFace == true) { slide, video ->
            FaceToFaceViewer(
                media = slide.item.media,
                mediaItems = listOf(slide.item.media),
                photoState = slide.photo,
                videoController = video,
                thumbnailLoader = thumbnailLoader,
                foldInfo = adaptiveInfo.foldInfo,
                onSelectMedia = {},
                onExit = sharedView.onExitFaceToFace,
                modifier = Modifier.fillMaxSize(),
            )
        } else null
    SlideshowHost(
        items = items,
        startId = startId,
        settings = settings,
        startVideosMuted = startVideosMuted,
        loadPhoto = viewModel::slideshowPhoto,
        onOptions = onOptions,
        onExit = onExit,
        suspended = optionsOpen,
        onShown = { slide, video ->
            shown = slide
            shownVideo = video
        },
        alternateStage = faceToFace,
    )
}
