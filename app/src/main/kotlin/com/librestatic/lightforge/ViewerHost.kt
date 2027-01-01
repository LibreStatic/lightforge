package com.librestatic.lightforge

import android.app.Activity
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.librestatic.lightforge.core.designsystem.GalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.model.isOnDevice
import com.librestatic.lightforge.core.model.isServer
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.viewer.HoldSlowMotionSession
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.SlowMotionClip
import com.librestatic.lightforge.feature.viewer.RepairVideoHost
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import com.librestatic.lightforge.feature.viewer.ViewerContent
import com.librestatic.lightforge.feature.viewer.ViewerDetailsScaffold
import com.librestatic.lightforge.feature.viewer.ViewerStackUi
import com.librestatic.lightforge.feature.viewer.rememberViewerDetailsState
import com.librestatic.lightforge.feature.viewer.search.ViewerSearchMatch
import com.librestatic.lightforge.feature.viewer.shared.FaceToFaceViewer
import kotlinx.coroutines.delay

/** Where the viewer reads and keeps the place at which a video was left. */
internal interface ViewerPositions {
    /** Zero when there is none, or when the person does not want it remembered. */
    suspend fun saved(): Long

    /** [durationMillis] as the player knows it; zero when it does not. */
    fun save(positionMillis: Long, durationMillis: Long)
}

/** What can be done with the item on screen. An action that is null does not appear. */
internal data class ViewerItemActions(
    val isFavorite: Boolean = false,
    val onToggleFavorite: (() -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onShareSanitized: (() -> Unit)? = null,
    val onEdit: (() -> Unit)? = null,
    val onRename: (() -> Unit)? = null,
    val onCopy: (() -> Unit)? = null,
    /** What [onCopy] is called for an item that is not on this device; null keeps "Copy to folder". */
    val downloadLabel: String? = null,
    val onMove: (() -> Unit)? = null,
    val onOpenWith: (() -> Unit)? = null,
    val onSetAs: (() -> Unit)? = null,
    val onPrint: (() -> Unit)? = null,
    val onRepairDate: (() -> Unit)? = null,
    val onEditLocation: (() -> Unit)? = null,
    val onTrash: (() -> Unit)? = null,
    val trashLabel: String? = null,
    val onDelete: (() -> Unit)? = null,
    val deleteLabel: String? = null,
    val onArchive: (() -> Unit)? = null,
    val archiveLabel: String? = null,
    val onMoveToPrivate: (() -> Unit)? = null,
    val onMotionPhoto: (() -> Unit)? = null,
    val motionPhotoLabel: String? = null,
    val onSlideshow: (() -> Unit)? = null,
    val onCast: (() -> Unit)? = null,
    val onSaveFrame: ((positionMillis: Long) -> Unit)? = null,
    val onSaveSlowMotionClip: (SlowMotionClip) -> Unit = {},
    val onAddSubtitleFile: (() -> Unit)? = null,
    val onSearchText: ((String) -> Unit)? = null,
    val searchMatch: ViewerSearchMatch? = null,
    val stack: ViewerStackUi? = null,
) {
    /**
     * The same actions for the item named [key]. Nothing that asks Android for a change is left for a photo of a
     * server, whatever its source offers: Android does not know that photo, and the number in its key could be the one
     * of another photo. Being a favourite and being archived stay, because they are kept in the app; [byHome] sends them
     * to the right place. [onDelete] stays too: there it deletes on the server, behind that server's own permission.
     */
    fun allowedFor(key: MediaKey?): ViewerItemActions =
        if (key == null || key.isOnDevice) this
        else copy(
            onMove = null,
            onRepairDate = null,
            onEditLocation = null,
            onTrash = null,
            trashLabel = null,
            onMoveToPrivate = null,
            stack = null,
        )
}

/** Runs [server] with the number the app gave to a photo of a server, and [device] for any other. */
internal inline fun <T> MediaKey.byHome(server: (id: Long) -> T, device: (MediaKey) -> T): T =
    if (isServer) server(mediaStoreId) else device(this)

/**
 * Without the photos of servers: their numbers could be the ones of other photos on the device, and what is asked of
 * Android goes by the number.
 */
internal fun List<MediaActionTarget>.onThisDevice(): List<MediaActionTarget> = filter { it.key.isOnDevice }

/**
 * What the viewer needs from the place where the item on screen lives. There is one for each item, not one for the
 * viewer, because photos of the device and of servers can be next to each other in the same pager.
 */
internal class ViewerItemSource(
    /** Where this app reads the item; null while it is not ready. */
    val address: Uri?,
    /** False to leave a video paused whatever the settings say. */
    val autoplay: Boolean = true,
    val trashed: Boolean = false,
    val positions: ViewerPositions,
    /** With the player of the item, for what depends on it. */
    val actions: @Composable (VideoViewerController?) -> ViewerItemActions,
    val details: @Composable (PaddingValues) -> Unit,
    /** Over the item, for example while it arrives. */
    val notice: @Composable () -> Unit = {},
)

/**
 * The viewer for any item: the player and its settings, slow motion, the outer screen, the details panel and
 * [ViewerContent]. What changes with the place of the item comes from its [source].
 */
@Composable
internal fun ViewerHost(
    media: ViewerMedia,
    mediaItems: List<ViewerMedia>,
    source: ViewerItemSource,
    photoState: PhotoLoadState?,
    adjacentPhotoStates: Map<MediaKey, PhotoLoadState.Ready>,
    thumbnailLoader: ThumbnailLoader?,
    viewModel: GalleryViewModel,
    adaptiveInfo: GalleryAdaptiveLayoutInfo,
    showDetails: Boolean,
    onShowDetails: () -> Unit,
    onHideDetails: () -> Unit,
    onBack: () -> Unit,
    onSelectMedia: (ViewerMedia) -> Unit,
    sessionVideoMuted: Boolean?,
    onSessionVideoMutedChange: (Boolean?) -> Unit,
) {
    val context = LocalContext.current
    val address = source.address
    val quickSlowMotionSave by viewModel.quickSlowMotionSave.collectAsState()
    val gallerySettings by viewModel.gallerySettings.collectAsState()
    ViewerBrightness(gallerySettings.playback.maximumBrightness)
    // Building and preparing ExoPlayer (and claiming a hardware decoder) on the frame the open
    // transition starts made heavy videos stutter; wait until the surface has settled and let the
    // thumbnail poster carry the motion in the meantime.
    val surfaceSettled = LocalSurfaceFocusReady.current
    val controllerHolder = remember(media.viewerId) { VideoControllerHolder() }
    var createdVideoController by controllerHolder.controller
    if (media.kind == MediaKind.Video) LaunchedEffect(media.viewerId, surfaceSettled, address) {
        if (address == null || !surfaceSettled || createdVideoController != null) return@LaunchedEffect
        withFrameNanos { }
        createdVideoController = VideoViewerController(context, initialLooping = gallerySettings.playback.loopVideos).also {
            it.select(
                address,
                autoplay = gallerySettings.playback.autoplayVideos && source.autoplay,
                startMuted = sessionVideoMuted ?: gallerySettings.playback.startVideosMuted,
            )
        }
    }
    // Effects below key on and dispose this composition's controller, never a later state value.
    val videoController = createdVideoController
    LaunchedEffect(videoController, gallerySettings.playback.loopVideos) {
        videoController?.setLooping(gallerySettings.playback.loopVideos)
    }
    var restoredVideoPosition by remember(media.viewerId) { mutableStateOf(false) }
    LaunchedEffect(videoController, media.viewerId, gallerySettings.playback.rememberVideoPosition) {
        val controller = videoController ?: return@LaunchedEffect
        if (gallerySettings.playback.rememberVideoPosition) {
            source.positions.saved().takeIf { it > 0L }?.let(controller::seekTo)
        }
        restoredVideoPosition = true
    }
    LaunchedEffect(videoController, media.viewerId, restoredVideoPosition) {
        val controller = videoController ?: return@LaunchedEffect
        if (!restoredVideoPosition) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            source.positions.save(controller.currentPositionMillis(), controller.durationMillis())
        }
    }
    val interpolationEngine = gallerySettings.playback.frameInterpolationEngine.toInterpolationEngine()
    val slowMotionSession = if (media.kind == MediaKind.Video && address != null) {
        remember(media.viewerId, address, interpolationEngine) { HoldSlowMotionSession(context, address, interpolationEngine) }
    } else null
    LaunchedEffect(slowMotionSession, videoController) {
        val session = slowMotionSession ?: return@LaunchedEffect
        val controller = videoController ?: return@LaunchedEffect
        while (true) {
            session.prepare(controller.currentPositionMillis())
            delay(1_000L)
        }
    }
    // The session outlives the controller's null -> ready transition: closing it with the controller
    // key cancelled its scope before the first hold, leaving "Preparing AI slow motion" forever.
    DisposableEffect(slowMotionSession) {
        onDispose { slowMotionSession?.close() }
    }
    DisposableEffect(videoController) {
        val positions = source.positions
        onDispose {
            videoController?.let { positions.save(it.currentPositionMillis(), it.durationMillis()) }
            videoController?.close()
        }
    }
    LaunchedEffect(videoController) {
        viewModel.hardwareVolumeKeys.collect { videoController?.unmute(); onSessionVideoMutedChange(false) }
    }
    val viewerDetailsState = rememberViewerDetailsState()
    val sharedView = rememberSharedViewState(
        media = media,
        photoState = photoState,
        videoController = videoController,
        thumbnailLoader = thumbnailLoader,
        appearance = gallerySettings.appearance,
        trashContext = source.trashed,
        adaptiveInfo = adaptiveInfo,
    )
    val actions = source.actions(videoController).allowedFor(media.mediaKey)
    val viewer: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            ViewerContent(
                media = media,
                mediaItems = mediaItems,
                backgroundAudio = gallerySettings.playback.backgroundAudio,
                onCast = actions.onCast,
                stack = actions.stack,
                photoState = photoState,
                adjacentPhotoStates = adjacentPhotoStates,
                videoController = videoController,
                thumbnailLoader = thumbnailLoader,
                isFavorite = actions.isFavorite,
                onBack = onBack,
                onToggleFavorite = actions.onToggleFavorite,
                onShare = actions.onShare,
                onDetails = onShowDetails,
                onEdit = actions.onEdit,
                onMotionPhoto = actions.onMotionPhoto,
                motionPhotoLabel = actions.motionPhotoLabel,
                onRename = actions.onRename,
                onCopy = actions.onCopy,
                downloadLabel = actions.downloadLabel,
                onMove = actions.onMove,
                onOpenWith = actions.onOpenWith,
                onSetAs = actions.onSetAs,
                onPrint = actions.onPrint,
                onRepairDate = actions.onRepairDate,
                onEditLocation = actions.onEditLocation,
                onShareSanitized = actions.onShareSanitized,
                onTrash = actions.onTrash,
                onDelete = actions.onDelete,
                deleteActionLabel = actions.deleteLabel,
                onArchive = actions.onArchive,
                archiveActionLabel = actions.archiveLabel,
                onMoveToPrivate = actions.onMoveToPrivate,
                onSelectMedia = onSelectMedia,
                trashActionLabel = actions.trashLabel,
                onContentTap = { videoController?.let { it.unmute(); onSessionVideoMutedChange(false) } },
                slowMotionSession = slowMotionSession,
                onSaveSlowMotionClip = actions.onSaveSlowMotionClip,
                slowMotionSaveProgress = quickSlowMotionSave.progress,
                onCancelSlowMotionSave = viewModel::cancelQuickSlowMotionSave,
                slowMotionSaveCompletionGeneration = quickSlowMotionSave.completionGeneration,
                gestureSettings = gallerySettings.gestures,
                viewerHdrPhotos = gallerySettings.playback.viewerHdrPhotos,
                onMuteToggle = { muted -> onSessionVideoMutedChange(muted) },
                playbackSpeed = gallerySettings.playback.videoPlaybackSpeed,
                onPlaybackSpeedChange = { speed -> viewModel.updateGallerySettings { it.copy(playback = it.playback.copy(videoPlaybackSpeed = speed)) } },
                onAddSubtitleFile = actions.onAddSubtitleFile,
                videoScrubbingMode = gallerySettings.playback.videoScrubbingMode,
                textRecognizer = rememberViewerTextRecognizer(),
                qrSource = rememberViewerQrSource(viewModel),
                textSource = rememberViewerTextSource(viewModel),
                sphereSource = rememberViewerSphereSource(viewModel, address),
                onSearchText = actions.onSearchText,
                searchMatch = actions.searchMatch,
                detailsState = viewerDetailsState,
                modifier = Modifier.fillMaxSize(),
                onSlideshow = actions.onSlideshow,
                onSaveFrame = actions.onSaveFrame,
                onShowOnOuterDisplay = sharedView.onShowOnOuterDisplay,
                onFaceToFace = sharedView.onFaceToFace,
                outerDisplayActive = sharedView.outerDisplayActive,
                onStopOuterDisplay = sharedView.onStopOuterDisplay,
                onPhotoZoomChanged = sharedView.onPhotoZoomChanged,
            )
            source.notice()
        }
    }
    if (sharedView.faceToFace) {
        FaceToFaceViewer(
            media = media,
            mediaItems = mediaItems,
            photoState = photoState,
            adjacentPhotoStates = adjacentPhotoStates,
            videoController = videoController,
            thumbnailLoader = thumbnailLoader,
            foldInfo = adaptiveInfo.foldInfo,
            onSelectMedia = onSelectMedia,
            onExit = sharedView.onExitFaceToFace,
            modifier = Modifier.fillMaxSize(),
        )
    } else ViewerDetailsScaffold(
        open = showDetails,
        onOpen = onShowDetails,
        onClose = onHideDetails,
        sidePanel = adaptiveInfo.supportsTwoPane,
        state = viewerDetailsState,
        foldInfo = adaptiveInfo.foldInfo,
        viewer = {
            RepairVideoHost(
                controller = videoController.takeUnless { source.trashed },
                picker = { uri, pick, dismiss -> RepairVideoPicker(uri, pick, dismiss) },
                content = viewer,
            )
        },
        details = source.details,
    )
}

private fun VideoViewerController.durationMillis(): Long = (state.value as? VideoViewerState.Ready)?.durationMillis ?: 0L

/** The screen as bright as it goes while the viewer is there, when the person chose that. */
@Composable
internal fun ViewerBrightness(maximum: Boolean) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val viewerWindow = (hostView.parent as? DialogWindowProvider)?.window
        ?: (context as? Activity)?.window
    DisposableEffect(viewerWindow, maximum) {
        val window = viewerWindow
        val previous = window?.attributes?.screenBrightness
        if (maximum) {
            window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
        }
        onDispose {
            if (previous != null) window.attributes = window.attributes.apply { screenBrightness = previous }
        }
    }
}

/**
 * Owns the controller created for one file. If the file changes on the frame the controller is
 * assigned, no composition ever observes it, so the effect keyed on it would never close it; closing
 * it when this holder is forgotten (or abandoned) covers that window. `close()` is idempotent.
 */
internal class VideoControllerHolder : RememberObserver {
    val controller = mutableStateOf<VideoViewerController?>(null)
    override fun onRemembered() = Unit
    override fun onForgotten() { controller.value?.close() }
    override fun onAbandoned() { controller.value?.close() }
}
