package com.librestatic.lightforge

import android.net.Uri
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.shared.FaceToFaceViewer
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowHost
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowItem
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowOptionsSheet
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowSlide
import com.librestatic.lightforge.feature.viewer.R as ViewerR
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How long a slideshow waits for the outer display to be reported before using face to face. */
private const val OUTER_DISPLAY_WAIT_MILLIS = 1_500L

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
    var loaded by remember { mutableStateOf<List<TimelineMedia>>(emptyList()) }
    SlideshowStage(
        load = {
            loaded = viewModel.slideshowItems(source)
            loaded.map { SlideshowItem(it, viewModel.mediaUri(it)) }
        },
        startId = (source as? SlideshowSource.Viewer)?.current?.viewerId,
        loadPhoto = viewModel::slideshowPhoto,
        viewModel = viewModel,
        adaptiveInfo = adaptiveInfo,
        thumbnailLoader = thumbnailLoader,
        onExit = { lastShown ->
            if (source is SlideshowSource.Viewer && lastShown != null) {
                loaded.firstOrNull { it.viewerId == lastShown }?.let(viewModel::selectViewerMedia)
            }
            onExit()
        },
    )
}

/** The slideshow for items from anywhere: [load] is asked for them once the person starts it. */
@Composable
internal fun SlideshowStage(
    load: suspend () -> List<SlideshowItem>,
    startId: String?,
    loadPhoto: (Uri) -> Flow<PhotoLoadState>,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    thumbnailLoader: ThumbnailLoader?,
    /** With the last item shown, or null when none was. */
    onExit: (lastShownId: String?) -> Unit,
) {
    val context = LocalContext.current
    val gallerySettings by viewModel.gallerySettings.collectAsState()
    val settings = gallerySettings.slideshow
    var started by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<SlideshowItem>?>(null) }

    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect
        items = load()
    }
    val loaded = items
    val emptyMessage = stringResource(ViewerR.string.slideshow_empty)
    LaunchedEffect(loaded) {
        if (loaded != null && loaded.isEmpty()) {
            Toast.makeText(context, emptyMessage, Toast.LENGTH_SHORT).show()
            onExit(null)
        }
    }
    val updateSettings = { next: com.librestatic.lightforge.core.preferences.SlideshowSettings ->
        viewModel.updateGallerySettings { it.copy(slideshow = next) }
    }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (loaded != null && loaded.isNotEmpty()) {
            RunningSlideshow(
                items = loaded,
                startId = startId,
                loadPhoto = loadPhoto,
                viewModel = viewModel,
                adaptiveInfo = adaptiveInfo,
                thumbnailLoader = thumbnailLoader,
                settings = settings,
                startVideosMuted = gallerySettings.playback.startVideosMuted,
                optionsOpen = showOptions,
                onOptions = { showOptions = true },
                onExit = onExit,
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
                    if (!started) onExit(null)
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
    items: List<SlideshowItem>,
    startId: String?,
    loadPhoto: (Uri) -> Flow<PhotoLoadState>,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    thumbnailLoader: ThumbnailLoader?,
    settings: com.librestatic.lightforge.core.preferences.SlideshowSettings,
    startVideosMuted: Boolean,
    optionsOpen: Boolean,
    onOptions: () -> Unit,
    onExit: (String?) -> Unit,
) {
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
    val latestShared by rememberUpdatedState(sharedView)
    LaunchedEffect(hasShared) {
        if (!hasShared || mirrorStarted) return@LaunchedEffect
        // The system reports a free outer display a moment after it is asked. Choosing before the
        // answer arrives always picked face to face, so wait briefly for it.
        val showOnOuter = withTimeoutOrNull(OUTER_DISPLAY_WAIT_MILLIS) {
            snapshotFlow { latestShared?.onShowOnOuterDisplay }.filterNotNull().first()
        }
        mirrorStarted = true
        (showOnOuter ?: latestShared?.onFaceToFace)?.invoke()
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
        loadPhoto = loadPhoto,
        onOptions = onOptions,
        onExit = onExit,
        suspended = optionsOpen,
        onShown = { slide, video ->
            // Rebuilding the plan clears the slide for a moment; dropping it would end the sharing.
            if (slide != null) shown = slide
            shownVideo = video
        },
        alternateStage = faceToFace,
    )
}
