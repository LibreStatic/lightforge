package com.librestatic.lightforge

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.designsystem.GalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.shared.FaceToFaceViewer
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowHost
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowItem
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowOptionsSheet
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowProgress
import com.librestatic.lightforge.feature.viewer.slideshow.SlideshowSlide
import com.librestatic.lightforge.feature.viewer.R as ViewerR

/** Where a slideshow takes its items from; the entry points describe it, the view model resolves it. */
internal sealed interface SlideshowSource {
    /** The item open in the viewer; [fallback] is the viewer's loaded window, used when its query cannot be walked. */
    data class Viewer(val current: TimelineMedia, val fallback: List<TimelineMedia>) : SlideshowSource

    data class Album(val album: AlbumSummary, val filter: AlbumMediaFilter, val sort: AlbumSort) : SlideshowSource

    data object Selection : SlideshowSource
}

/** Only metadata survives screen recreation or locking. Players and surfaces belong to the UI. */
internal class SlideshowSession(val source: SlideshowSource) {
    var started by mutableStateOf(false)
    var showOptions by mutableStateOf(true)
    var items by mutableStateOf<List<TimelineMedia>?>(null)
    val progress = SlideshowProgress((source as? SlideshowSource.Viewer)?.current?.viewerId)
}

/**
 * A slideshow from [session]: the options sheet first, then the full-screen slideshow. Closing it
 * through [onExit] leaves the app where it was; from the viewer the last item shown becomes the
 * one the viewer shows.
 */
@Composable
internal fun SlideshowOverlay(
    session: SlideshowSession,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    thumbnailLoader: ThumbnailLoader?,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val gallerySettings by viewModel.gallerySettings.collectAsState()
    val settings = gallerySettings.slideshow
    val source = session.source
    val loaded = session.items
    BackHandler(enabled = session.started && loaded == null) { onExit() }
    LaunchedEffect(session, session.started) {
        if (session.started && session.items == null) session.items = viewModel.slideshowItems(source)
    }
    val emptyMessage = stringResource(ViewerR.string.slideshow_empty)
    val noMatches = remember(loaded, settings.includeVideos) {
        loaded != null && loaded.none { settings.includeVideos || it.kind != MediaKind.Video }
    }
    LaunchedEffect(noMatches, session.showOptions) {
        if (noMatches) {
            Toast.makeText(context, emptyMessage, Toast.LENGTH_SHORT).show()
            if (!session.showOptions) onExit()
        }
    }
    val updateSettings = { next: com.librestatic.lightforge.core.preferences.SlideshowSettings ->
        viewModel.updateGallerySettings { it.copy(slideshow = next) }
    }

    val backdrop = if (session.started) Modifier.fillMaxSize().background(Color.Black) else Modifier
    Box(backdrop, contentAlignment = Alignment.Center) {
        if (loaded != null && !noMatches) {
            RunningSlideshow(
                progress = session.progress,
                media = loaded,
                viewModel = viewModel,
                adaptiveInfo = adaptiveInfo,
                thumbnailLoader = thumbnailLoader,
                settings = settings,
                startVideosMuted = gallerySettings.playback.startVideosMuted,
                videoPlaybackSpeed = gallerySettings.playback.videoPlaybackSpeed,
                optionsOpen = session.showOptions,
                onOptions = { session.showOptions = true },
                onExit = { lastShown ->
                    if (source is SlideshowSource.Viewer && lastShown != null) {
                        loaded.firstOrNull { it.viewerId == lastShown }?.let(viewModel::selectViewerMedia)
                    }
                    onExit()
                },
            )
        } else if (session.started && loaded == null) {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.CircularProgressIndicator() }
        }
        if (session.showOptions) {
            SlideshowOptionsSheet(
                settings = settings,
                onSettingsChange = updateSettings,
                onDismiss = {
                    session.showOptions = false
                    if (!session.started || noMatches) onExit()
                },
                onStart = if (session.started) null else ({
                    session.started = true
                    session.showOptions = false
                }),
            )
        }
    }
}

@Composable
private fun RunningSlideshow(
    progress: SlideshowProgress,
    media: List<TimelineMedia>,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    thumbnailLoader: ThumbnailLoader?,
    settings: com.librestatic.lightforge.core.preferences.SlideshowSettings,
    startVideosMuted: Boolean,
    videoPlaybackSpeed: Float,
    optionsOpen: Boolean,
    onOptions: () -> Unit,
    onExit: (String?) -> Unit,
) {
    val items = remember(media) { media.map { SlideshowItem(it, viewModel.mediaUri(it)) } }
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
    if (sharedView != null) {
        var mirrorStarted by remember { mutableStateOf(false) }
        val startMirror = sharedView.onShowOnOuterDisplay ?: sharedView.onFaceToFace
        LaunchedEffect(sharedView.onShowOnOuterDisplay != null, sharedView.onFaceToFace != null) {
            if (!mirrorStarted && startMirror != null) {
                startMirror()
                mirrorStarted = true
            }
        }
    }
    val faceToFace: (@Composable (SlideshowSlide, VideoViewerController?, @Composable () -> Unit) -> Unit)? =
        if (sharedView?.faceToFace == true) { slide, video, controls ->
            FaceToFaceViewer(
                media = slide.item.media,
                mediaItems = listOf(slide.item.media),
                photoState = slide.photo,
                videoController = video,
                thumbnailLoader = thumbnailLoader,
                foldInfo = adaptiveInfo.foldInfo,
                onSelectMedia = {},
                onExit = sharedView.onExitFaceToFace,
                playbackControls = controls,
                manageColorMode = false,
                modifier = Modifier.fillMaxSize(),
            )
        } else null
    SlideshowHost(
        items = items,
        progress = progress,
        settings = settings,
        startVideosMuted = startVideosMuted,
        videoPlaybackSpeed = videoPlaybackSpeed,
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
