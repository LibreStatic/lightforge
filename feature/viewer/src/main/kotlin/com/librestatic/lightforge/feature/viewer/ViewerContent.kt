package com.librestatic.lightforge.feature.viewer

import android.widget.ImageView
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.text.style.TextAlign
import com.librestatic.lightforge.core.thumbnail.setViewerAnimationRunning
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.librestatic.lightforge.core.preferences.VideoDoubleTapAction
import com.librestatic.lightforge.core.preferences.VideoHoldAction
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.librestatic.lightforge.core.designsystem.mediaDragOut
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.designsystem.GalleryAnimatedVisibility
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.ZoomPanState
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.GalleryMotionEdge
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.feature.viewer.shared.AbLoopMarkers
import com.librestatic.lightforge.feature.viewer.shared.PlaybackSpeedOptions
import com.librestatic.lightforge.feature.viewer.shared.VideoPlaybackSpeedControl
import com.librestatic.lightforge.feature.viewer.shared.VideoPlaybackSpeedSheet
import com.librestatic.lightforge.feature.viewer.shared.VideoTrackPickerSheet
import com.librestatic.lightforge.feature.viewer.shared.VideoTrackPickerControl
import com.librestatic.lightforge.feature.viewer.shared.VideoSubtitleOverlay
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.preferences.VideoScrubbingMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.min
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.graphics.Brush
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import com.librestatic.lightforge.feature.viewer.textselect.PhotoLayerTransform
import com.librestatic.lightforge.feature.viewer.qr.QrChip
import com.librestatic.lightforge.feature.viewer.search.ViewerSearchMatch
import com.librestatic.lightforge.feature.viewer.search.ViewerSearchMatchChip
import com.librestatic.lightforge.feature.viewer.qr.QrCodeSheet
import com.librestatic.lightforge.feature.viewer.qr.QrOutline
import com.librestatic.lightforge.feature.viewer.qr.QrViewerCode
import com.librestatic.lightforge.feature.viewer.qr.ViewerChipRow
import com.librestatic.lightforge.feature.viewer.qr.ViewerQrSource
import com.librestatic.lightforge.feature.viewer.qr.rememberViewerQrCodes
import com.librestatic.lightforge.feature.viewer.sphere.SphereChip
import com.librestatic.lightforge.feature.viewer.sphere.ViewerSphereHost
import com.librestatic.lightforge.feature.viewer.sphere.ViewerSphereSource
import com.librestatic.lightforge.feature.viewer.sphere.rememberViewerSphere
import com.librestatic.lightforge.feature.viewer.text.TextChip
import com.librestatic.lightforge.feature.viewer.text.TextInPhotoPanel
import com.librestatic.lightforge.feature.viewer.text.ViewerTextSource
import com.librestatic.lightforge.feature.viewer.text.rememberViewerDetectedText
import com.librestatic.lightforge.feature.viewer.textselect.TextRecognitionProgress
import com.librestatic.lightforge.feature.viewer.textselect.TextSelectionController
import com.librestatic.lightforge.feature.viewer.textselect.TextSelectionHighlights
import com.librestatic.lightforge.feature.viewer.textselect.TextSelectionToolbar
import com.librestatic.lightforge.feature.viewer.textselect.ViewerTextRecognizer
import com.librestatic.lightforge.feature.viewer.textselect.detectTextSelectionGestures
import com.librestatic.lightforge.feature.viewer.textselect.fitCenterRect
import com.librestatic.lightforge.feature.viewer.textselect.rememberTextSelectionLongPress
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuIcons
import com.librestatic.lightforge.feature.viewer.shared.SharedZoom
import com.librestatic.lightforge.feature.viewer.pip.LocalViewerPip
import com.librestatic.lightforge.feature.viewer.pip.PipRect
import com.librestatic.lightforge.feature.viewer.pip.PipSpec
import com.librestatic.lightforge.feature.viewer.pip.canEnterPip
import com.librestatic.lightforge.feature.viewer.pip.clampPipAspectRatio
import com.librestatic.lightforge.feature.viewer.pip.fitVideoRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.outlined.Cast

@Composable
fun ViewerContent(
    media: ViewerMedia,
    mediaItems: List<ViewerMedia>,
    photoState: PhotoLoadState?,
    adjacentPhotoStates: Map<MediaKey, PhotoLoadState.Ready> = emptyMap(),
    videoController: VideoViewerController?,
    thumbnailLoader: ThumbnailLoader?,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onShareSanitized: (() -> Unit)?,
    onDetails: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onRename: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onMove: (() -> Unit)?,
    onOpenWith: (() -> Unit)?,
    onSetAs: (() -> Unit)?,
    onPrint: (() -> Unit)?,
    onRepairDate: (() -> Unit)?,
    onEditLocation: (() -> Unit)? = null,
    onTrash: (() -> Unit)?,
    onSelectMedia: (ViewerMedia) -> Unit,
    onArchive: (() -> Unit)? = null,
    archiveActionLabel: String? = null,
    onMoveToPrivate: (() -> Unit)? = null,
    trashActionLabel: String? = null,
    onDelete: (() -> Unit)? = null,
    deleteActionLabel: String? = null,
    onMotionPhoto: (() -> Unit)? = null,
    motionPhotoLabel: String? = null,
    onContentTap: () -> Unit = {},
    slowMotionSession: HoldSlowMotionSession? = null,
    onSaveSlowMotionClip: (SlowMotionClip) -> Unit = {},
    slowMotionSaveProgress: Float? = null,
    slowMotionSaveCompletionGeneration: Long = 0,
    onCancelSlowMotionSave: () -> Unit = {},
    gestureSettings: GestureSettings = GestureSettings(),
    onMuteToggle: (Boolean) -> Unit = {},
    /** Saved speed from settings; applied to the video controller whenever it changes. */
    playbackSpeed: Float = 1f,
    onPlaybackSpeedChange: (Float) -> Unit = {},
    /** Opens the file picker for a subtitle file; null hides the "Add subtitle file" row. */
    onAddSubtitleFile: (() -> Unit)? = null,
    videoScrubbingMode: VideoScrubbingMode = VideoScrubbingMode.LegacySeekBar,
    textRecognizer: ViewerTextRecognizer? = null,
    /** Finds QR codes and barcodes in the photo for the chip row; null leaves the feature off. */
    qrSource: ViewerQrSource? = null,
    /** Finds the text of the photo for the chip row; null leaves the Text chip off. */
    textSource: ViewerTextSource? = null,
    /** Reaches the photo's bytes and the motion-control preference for the 360 degree view; null leaves it off. */
    sphereSource: ViewerSphereSource? = null,
    /** Why this photo matched the search it was opened from (its OCR text); null shows nothing. */
    searchMatch: ViewerSearchMatch? = null,
    /** Opens Search with the given words from the Text sheet; null hides that action. */
    onSearchText: ((String) -> Unit)? = null,
    /** Details surface driven by the swipe-up gesture; null opens Details through [onDetails]. */
    detailsState: ViewerDetailsState? = null,
    /** Opens the slideshow options from this item; null hides the menu item. */
    onSlideshow: (() -> Unit)? = null,
    /** Opens the Cast to TV sheet; null hides the Cast button (feature off, trash). */
    onCast: (() -> Unit)? = null,
    /** Saves the paused video's current frame as a still; receives the position in ms. Null hides the actions. */
    onSaveFrame: ((positionMs: Long) -> Unit)? = null,
    /** Shows the media on the outer screen; null hides the menu item. */
    onShowOnOuterDisplay: (() -> Unit)? = null,
    /** Opens the face-to-face split view; null hides the menu item. */
    onFaceToFace: (() -> Unit)? = null,
    outerDisplayActive: Boolean = false,
    onStopOuterDisplay: (() -> Unit)? = null,
    /** Reports the photo's zoom and pan, normalized, so a shared view can mirror it. */
    onPhotoZoomChanged: ((SharedZoom) -> Unit)? = null,
    /** True while the activity is in picture-in-picture; defaults to the host's [LocalViewerPip] state. */
    isInPip: Boolean = false,
    /** Show Ultra HDR photos with their gain map (HDR window mode on capable screens). */
    viewerHdrPhotos: Boolean = true,
    /** Enters picture-in-picture from the video chrome; defaults to the host's [LocalViewerPip]. */
    onEnterPip: (() -> Unit)? = null,
    /** Keep a playing video's audio going (media notification) after the app is left; off for private media. */
    backgroundAudio: Boolean = false,
    /** The stack of the photo on screen: its photos take the place of the thumbnail strip. */
    stack: ViewerStackUi? = null,
    /** What [onCopy] is called for media that is not on this device yet; null keeps "Copy to folder". */
    downloadLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    ViewerInput(
        media = media,
        mediaItems = mediaItems,
        photoState = photoState,
        adjacentPhotoStates = adjacentPhotoStates,
        videoController = videoController,
        thumbnailLoader = thumbnailLoader,
        isFavorite = isFavorite,
        onBack = onBack,
        onToggleFavorite = onToggleFavorite,
        onShare = onShare,
        onShareSanitized = onShareSanitized,
        onDetails = onDetails,
        onEdit = onEdit,
        onRename = onRename,
        onCopy = onCopy,
        onMove = onMove,
        onOpenWith = onOpenWith,
        onSetAs = onSetAs,
        onPrint = onPrint,
        onRepairDate = onRepairDate,
        onEditLocation = onEditLocation,
        onTrash = onTrash,
        onSelectMedia = onSelectMedia,
        onArchive = onArchive,
        archiveActionLabel = archiveActionLabel,
        onMoveToPrivate = onMoveToPrivate,
        trashActionLabel = trashActionLabel,
        onDelete = onDelete,
        deleteActionLabel = deleteActionLabel,
        onMotionPhoto = onMotionPhoto,
        motionPhotoLabel = motionPhotoLabel,
        onContentTap = onContentTap,
        slowMotionSession = slowMotionSession,
        onSaveSlowMotionClip = onSaveSlowMotionClip,
        slowMotionSaveProgress = slowMotionSaveProgress,
        slowMotionSaveCompletionGeneration = slowMotionSaveCompletionGeneration,
        onCancelSlowMotionSave = onCancelSlowMotionSave,
        gestureSettings = gestureSettings,
        onMuteToggle = onMuteToggle,
        playbackSpeed = playbackSpeed,
        onPlaybackSpeedChange = onPlaybackSpeedChange,
        onAddSubtitleFile = onAddSubtitleFile,
        videoScrubbingMode = videoScrubbingMode,
        textRecognizer = textRecognizer,
        qrSource = qrSource,
        textSource = textSource,
        sphereSource = sphereSource,
        searchMatch = searchMatch,
        onSearchText = onSearchText,
        detailsState = detailsState,
        onSlideshow = onSlideshow,
        onCast = onCast,
        onSaveFrame = onSaveFrame,
        onShowOnOuterDisplay = onShowOnOuterDisplay,
        onFaceToFace = onFaceToFace,
        outerDisplayActive = outerDisplayActive,
        onStopOuterDisplay = onStopOuterDisplay,
        onPhotoZoomChanged = onPhotoZoomChanged,
        isInPip = isInPip,
        viewerHdrPhotos = viewerHdrPhotos,
        onEnterPip = onEnterPip,
        backgroundAudio = backgroundAudio,
        stack = stack,
        downloadLabel = downloadLabel,
        modifier = modifier,
    ).ViewerScreen()
}

/**
 * Everything [ViewerContent] receives, in one object. With each value as its own parameter, the screen
 * needed more than 256 registers and R8 generated code that Android refuses to run (a VerifyError when
 * the viewer opens, in release builds only). It is a data class so that equal inputs still skip the screen.
 */
@Immutable
private data class ViewerInput(
    val media: ViewerMedia,
    val mediaItems: List<ViewerMedia>,
    val photoState: PhotoLoadState?,
    val adjacentPhotoStates: Map<MediaKey, PhotoLoadState.Ready>,
    val videoController: VideoViewerController?,
    val thumbnailLoader: ThumbnailLoader?,
    val isFavorite: Boolean,
    val onBack: () -> Unit,
    val onToggleFavorite: (() -> Unit)?,
    val onShare: (() -> Unit)?,
    val onShareSanitized: (() -> Unit)?,
    val onDetails: (() -> Unit)?,
    val onEdit: (() -> Unit)?,
    val onRename: (() -> Unit)?,
    val onCopy: (() -> Unit)?,
    val onMove: (() -> Unit)?,
    val onOpenWith: (() -> Unit)?,
    val onSetAs: (() -> Unit)?,
    val onPrint: (() -> Unit)?,
    val onRepairDate: (() -> Unit)?,
    val onEditLocation: (() -> Unit)?,
    val onTrash: (() -> Unit)?,
    val onSelectMedia: (ViewerMedia) -> Unit,
    val onArchive: (() -> Unit)?,
    val archiveActionLabel: String?,
    val onMoveToPrivate: (() -> Unit)?,
    val trashActionLabel: String?,
    val onDelete: (() -> Unit)?,
    val deleteActionLabel: String?,
    val onMotionPhoto: (() -> Unit)?,
    val motionPhotoLabel: String?,
    val onContentTap: () -> Unit,
    val slowMotionSession: HoldSlowMotionSession?,
    val onSaveSlowMotionClip: (SlowMotionClip) -> Unit,
    val slowMotionSaveProgress: Float?,
    val slowMotionSaveCompletionGeneration: Long,
    val onCancelSlowMotionSave: () -> Unit,
    val gestureSettings: GestureSettings,
    val onMuteToggle: (Boolean) -> Unit,
    val playbackSpeed: Float,
    val onPlaybackSpeedChange: (Float) -> Unit,
    val onAddSubtitleFile: (() -> Unit)?,
    val videoScrubbingMode: VideoScrubbingMode,
    val textRecognizer: ViewerTextRecognizer?,
    val qrSource: ViewerQrSource?,
    val textSource: ViewerTextSource?,
    val sphereSource: ViewerSphereSource?,
    val searchMatch: ViewerSearchMatch?,
    val onSearchText: ((String) -> Unit)?,
    val detailsState: ViewerDetailsState?,
    val onSlideshow: (() -> Unit)?,
    val onCast: (() -> Unit)?,
    val onSaveFrame: ((positionMs: Long) -> Unit)?,
    val onShowOnOuterDisplay: (() -> Unit)?,
    val onFaceToFace: (() -> Unit)?,
    val outerDisplayActive: Boolean,
    val onStopOuterDisplay: (() -> Unit)?,
    val onPhotoZoomChanged: ((SharedZoom) -> Unit)?,
    val isInPip: Boolean,
    val viewerHdrPhotos: Boolean,
    val onEnterPip: (() -> Unit)?,
    val backgroundAudio: Boolean,
    val stack: ViewerStackUi?,
    val downloadLabel: String?,
    val modifier: Modifier,
)

/** The viewer itself. A rule in the module's consumer-rules.pro keeps R8 from merging it back into [ViewerContent]. */
@Composable
private fun ViewerInput.ViewerScreen() {
    var textSelectionActive by remember(media.viewerId) { mutableStateOf(false) }
    val pipHost = LocalViewerPip.current
    val hostInPip = pipHost?.isInPip?.collectAsStateWithLifecycle()?.value == true
    val inPip = isInPip || hostInPip
    // Held for the whole viewer route (photos and videos share the pager). `media` and `photoState`
    // follow the settled page, so preloaded neighbours never switch the window to HDR.
    ViewerColorModeEffect(
        photoHdr = if (media.kind == MediaKind.Image) (photoState as? PhotoLoadState.Ready)?.hdr else null,
        hdrEnabled = viewerHdrPhotos,
        inPip = inPip,
    )
    // One for the whole visit: whoever hides the controls goes on from file to file without them.
    // They stay hidden when Android builds the screen again (a new theme, a new font size), not when something else is opened.
    val turning = LocalContext.current.findViewerActivity()
    var chromeShown by rememberSaveable(
        stateSaver = Saver(save = { shown -> shown || turning?.isChangingConfigurations != true }, restore = { it }),
    ) { mutableStateOf(true) }
    val controlsRule = remember { ViewerControlsRule() }
    // Picture-in-picture shows the bare video; the chrome comes back when the window expands.
    val chromeVisible = chromeShown && !inPip
    // The tap handler outlives recompositions, so it reads the live value through this.
    val currentChromeVisible by rememberUpdatedState(chromeVisible)
    // A sheet or dialog takes the window focus. The chrome waits for it instead of hiding underneath.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var menuExpanded by remember { mutableStateOf(false) }
    var contentZoomed by remember(media.viewerId) { mutableStateOf(false) }
    val qrCodes = rememberViewerQrCodes(media, photoState, qrSource)
    var selectedQr by remember(media.viewerId) { mutableStateOf<QrViewerCode?>(null) }
    val detectedText = rememberViewerDetectedText(media, photoState, textSource, textRecognizer)
    var textSheetOpen by remember(media.viewerId) { mutableStateOf(false) }
    val sphere = rememberViewerSphere(media, photoState, sphereSource)
    var seekAccumulation by remember(media.viewerId) { mutableStateOf<SeekAccumulation?>(null) }
    var playPausePulse by remember(media.viewerId) { mutableStateOf<PlayPausePulse?>(null) }
    LaunchedEffect(seekAccumulation) {
        if (seekAccumulation == null) return@LaunchedEffect
        delay(SEEK_ACCUMULATION_WINDOW_MILLIS)
        seekAccumulation = null
    }
    LaunchedEffect(playPausePulse) {
        if (playPausePulse == null) return@LaunchedEffect
        delay(PLAY_PAUSE_PULSE_MILLIS)
        playPausePulse = null
    }
    val repair = LocalRepairActions.current
    // These tools read the original file independently of the player.
    val slowMotionSession = this.slowMotionSession.takeUnless { repair?.active == true }
    val onSaveFrame = this.onSaveFrame.takeUnless { repair?.active == true }
    val slowMotionState by slowMotionSession?.state?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf<HoldSlowMotionState>(HoldSlowMotionState.Idle) }
    var zoomTapGeneration by remember(media.viewerId) { mutableIntStateOf(0) }
    var chromeInteractionGeneration by remember(media.viewerId) { mutableIntStateOf(0) }
    // Auto-hide fades the video chrome out while it stays in place and hit-testable, so a tap
    // that lands during the fade still reaches its action (F-E2E-08).
    var chromeAutoHiding by remember(media.viewerId) { mutableStateOf(false) }
    val chromeAutoHideAlpha by animateFloatAsState(
        targetValue = if (chromeAutoHiding) 0f else 1f,
        animationSpec = tween(if (chromeAutoHiding) VIDEO_CHROME_AUTO_HIDE_FADE_MILLIS else CHROME_FADE_MILLIS),
        label = "videoChromeAutoHide",
    )
    var zoomTapPosition by remember(media.viewerId) { mutableStateOf(Offset.Zero) }
    var gestureFeedback by remember(media.viewerId) { mutableStateOf<String?>(null) }
    // A finished save dismisses the Save button and confirms once; the counter is process-wide,
    // so only a change seen while this viewer is open counts.
    val slowMotionSavedMessage = stringResource(R.string.viewer_slow_motion_saved)
    var seenSlowMotionSaveGeneration by remember(media.viewerId) {
        mutableLongStateOf(slowMotionSaveCompletionGeneration)
    }
    LaunchedEffect(slowMotionSaveCompletionGeneration) {
        if (slowMotionSaveCompletionGeneration == seenSlowMotionSaveGeneration) return@LaunchedEffect
        seenSlowMotionSaveGeneration = slowMotionSaveCompletionGeneration
        slowMotionSession?.discardSavedClip()
        gestureFeedback = slowMotionSavedMessage
        delay(2_000L)
        gestureFeedback = null
    }
    // An unsaved clip offer or a failure message fades out on its own instead of sticking around;
    // a save in progress keeps the offer up so Cancel stays reachable.
    val slowMotionOfferIdle = (slowMotionState is HoldSlowMotionState.ReadyToSave && slowMotionSaveProgress == null) ||
        slowMotionState is HoldSlowMotionState.Failure
    LaunchedEffect(slowMotionState, slowMotionOfferIdle) {
        if (!slowMotionOfferIdle) return@LaunchedEffect
        delay(SLOW_MOTION_OFFER_TIMEOUT_MILLIS)
        slowMotionSession?.discardSavedClip()
    }
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context.findViewerActivity()
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    // The brightness gesture overrides the window brightness; give it back when the viewer closes
    // so the rest of the app does not stay dimmed or brightened.
    DisposableEffect(activity) {
        val window = activity?.window
        val original = window?.attributes?.screenBrightness
        onDispose {
            if (window != null && original != null) {
                window.attributes = window.attributes.apply { screenBrightness = original }
            }
        }
    }
    val videoState = videoController?.state?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(videoController, playbackSpeed) { videoController?.setChosenSpeed(playbackSpeed) }
    val videoWaiting = videoController?.waiting?.collectAsStateWithLifecycle()?.value == true
    val longServerWait = videoController?.longServerWait?.collectAsStateWithLifecycle(false)?.value == true
    // One that waits for more of the video is still playing for the person: the button pauses it.
    val videoIsPlaying = (videoState as? VideoViewerState.Ready)?.let { it.isPlaying || videoWaiting } == true
    val videoDurationMillis = (videoState as? VideoViewerState.Ready)?.durationMillis ?: 0L
    var videoPositionMillis by remember(media.viewerId) { mutableLongStateOf(0L) }
    var videoSparesServer by remember(media.viewerId) { mutableStateOf(false) }
    var videoLoadedMillis by remember(media.viewerId) { mutableStateOf<Long?>(null) }
    var videoScrubPositionMillis by remember(media.viewerId) { mutableLongStateOf(0L) }
    var videoScrubbing by remember(media.viewerId) { mutableStateOf(false) }
    var filmstripExpanded by rememberSaveable(media.viewerId, videoScrubbingMode) { mutableStateOf(false) }
    var filmstripUnavailable by remember(media.viewerId, media.generationModified) { mutableStateOf(false) }
    var filmstripStopRequest by remember { mutableIntStateOf(0) }
    var speedSheetOpen by remember(media.viewerId) { mutableStateOf(false) }
    var tracksSheetOpen by remember(media.viewerId) { mutableStateOf(false) }
    // The strip moves through the video and its row holds the controls; without frames the seek bar stands in.
    val stripSeeksVideo = media.kind == MediaKind.Video && videoController != null &&
        videoScrubbingMode == VideoScrubbingMode.Filmstrip && !filmstripUnavailable && repair?.active != true
    val filmstripSource = (videoState as? VideoViewerState.Ready)?.takeIf { stripSeeksVideo && it.durationMillis > 0L }
    val filmstripFrames = rememberFilmstripFrames(
        uri = filmstripSource?.uri,
        durationMillis = filmstripSource?.durationMillis ?: 0L,
        generation = media.generationModified,
        opened = filmstripExpanded,
        mayRead = videoSparesServer,
        onUnavailable = { filmstripUnavailable = true },
    )
    LaunchedEffect(videoController, media.viewerId, videoDurationMillis, videoScrubbing) {
        val controller = videoController ?: return@LaunchedEffect
        if (videoDurationMillis <= 0L) return@LaunchedEffect
        while (true) {
            // In steps, so that the bars are not drawn again for every bit that arrives.
            videoSparesServer = controller.hasServerToSpare()
            videoLoadedMillis = controller.loadedMillis()?.let { it / LOADED_STEP_MILLIS * LOADED_STEP_MILLIS }
            if (!videoScrubbing) {
                videoPositionMillis = controller.currentPositionMillis().coerceIn(0L, videoDurationMillis)
            }
            delay(VIDEO_POSITION_UPDATE_MILLIS)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentBackgroundAudio by rememberUpdatedState(backgroundAudio)
    val currentInPip by rememberUpdatedState(inPip)
    DisposableEffect(lifecycleOwner, videoController, media.viewerId) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            val controller = videoController
            if (event == Lifecycle.Event.ON_START && controller?.isBackgroundAudio == true) {
                // Back in the app: the viewer takes its player and picture back from the session.
                BackgroundAudio.takeBack(controller)
            }
            if (event == Lifecycle.Event.ON_STOP) {
                val handOver = controller != null && shouldHandOverToBackgroundAudio(
                    settingEnabled = currentBackgroundAudio,
                    isVideo = media.kind == MediaKind.Video,
                    isPlaying = controller.isPlayingNow,
                    inPip = currentInPip,
                    isPrivate = false,
                ) && BackgroundAudio.handOver(context, controller, media.displayName)
                if (!handOver) controller?.onBackground()
                videoScrubbing = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            // A background session keeps the player; the owner's close() ends it.
            if (videoController?.isBackgroundAudio != true) videoController?.onBackground()
        }
    }
    var videoBounds by remember(media.viewerId) { mutableStateOf<PipRect?>(null) }
    val pipVideoReady = videoState is VideoViewerState.Ready
    val pipAspectRatio = (videoState as? VideoViewerState.Ready)?.aspectRatio
        ?: if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else null
    val pipCanEnter = canEnterPip(media.kind == MediaKind.Video, pipVideoReady, outerDisplayActive)
    DisposableEffect(pipHost, videoController, media.viewerId) {
        val controller = videoController
        if (pipHost != null && controller != null && media.kind == MediaKind.Video) {
            pipHost.register(controller)
            onDispose { pipHost.unregister(controller) }
        } else {
            onDispose { }
        }
    }
    LaunchedEffect(pipHost, videoController, pipCanEnter, pipAspectRatio, videoIsPlaying, videoBounds) {
        if (pipHost == null || videoController == null || media.kind != MediaKind.Video) return@LaunchedEffect
        val ratio = clampPipAspectRatio(pipAspectRatio)
        pipHost.update(
            PipSpec(
                aspectRatio = ratio,
                sourceRect = videoBounds?.let { fitVideoRect(it, ratio) },
                isPlaying = videoIsPlaying,
                canEnter = pipCanEnter,
            ),
        )
    }
    val enterPip: (() -> Unit)? = onEnterPip ?: pipHost?.takeIf { pipCanEnter }?.let { host -> { host.requestEnter() } }
    fun beginVideoScrub() {
        if (videoScrubbing) return
        videoController?.beginScrubbing()
        videoScrubPositionMillis = videoPositionMillis
        videoScrubbing = true
        chromeInteractionGeneration++
    }
    fun seekVideoFromScrubber(positionMillis: Long) {
        if (!videoScrubbing) beginVideoScrub()
        val position = positionMillis.coerceIn(0L, videoDurationMillis.coerceAtLeast(0L))
        videoScrubPositionMillis = position
        videoPositionMillis = position
        videoController?.seekTo(position)
    }
    fun finishVideoScrub() {
        if (!videoScrubbing) {
            videoController?.endScrubbing()
            return
        }
        videoController?.seekTo(videoScrubPositionMillis)
        videoController?.endScrubbing()
        videoScrubbing = false
        chromeInteractionGeneration++
    }
    /** A tap on one of the times of the video: -1 back, 1 forward. */
    fun skipFromTime(direction: Int) {
        val controller = videoController ?: return
        chromeInteractionGeneration++
        if (videoScrubbing) {
            // From where the strip is, not from where it would have stopped.
            filmstripStopRequest++
            finishVideoScrub()
        }
        val step = gestureSettings.videoSkipSeconds
        controller.seekBy(direction * step * 1_000L)
        seekAccumulation = accumulateSeek(seekAccumulation, direction, android.os.SystemClock.uptimeMillis(), step)
    }
    val displayedVideoPositionMillis = if (videoScrubbing) {
        videoScrubPositionMillis
    } else {
        videoPositionMillis
    }
    val filmstripVideo = filmstripSource?.let { ready ->
        VideoFilmstripConfig(
            uri = ready.uri,
            durationMillis = ready.durationMillis,
            positionMillis = displayedVideoPositionMillis,
            currentPositionMillis = { videoController?.currentPositionMillis() ?: 0L },
            isPlaying = videoIsPlaying,
            isScrubbing = videoScrubbing,
            frames = filmstripFrames,
            open = filmstripExpanded,
            onOpenChange = { open ->
                chromeInteractionGeneration++
                filmstripExpanded = open
            },
            onScrub = ::seekVideoFromScrubber,
            onScrubFinished = ::finishVideoScrub,
            stopRequest = filmstripStopRequest,
            abLoop = ready.abLoop,
        )
    }
    val systemBarsController = remember(activity, view) {
        activity?.window?.let { WindowCompat.getInsetsController(it, view) }
    }
    DisposableEffect(systemBarsController) {
        val controller = systemBarsController
        if (controller == null) return@DisposableEffect onDispose { }
        val previousBehavior = controller.systemBarsBehavior
        val previousLightStatusBars = controller.isAppearanceLightStatusBars
        val previousLightNavigationBars = controller.isAppearanceLightNavigationBars
        controller.systemBarsBehavior = HiddenSystemBarsBehavior
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = previousBehavior
            controller.isAppearanceLightStatusBars = previousLightStatusBars
            controller.isAppearanceLightNavigationBars = previousLightNavigationBars
        }
    }
    LaunchedEffect(systemBarsController, chromeVisible) {
        systemBarsController?.let { controller ->
            if (chromeVisible) controller.show(WindowInsetsCompat.Type.systemBars())
            else controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    // Whoever left the app and comes back finds the controls.
    DisposableEffect(lifecycleOwner) {
        var left = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) left = true
            if (event == Lifecycle.Event.ON_START && left) {
                left = false
                chromeShown = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(
        media.viewerId,
        media.kind,
        videoState is VideoViewerState.Ready,
        videoIsPlaying,
        chromeVisible,
        menuExpanded,
        windowFocused,
        chromeInteractionGeneration,
    ) {
        if (chromeVisible) chromeAutoHiding = false
        if (media.kind != MediaKind.Video) return@LaunchedEffect
        if (controlsRule.shows(media.viewerId, ready = videoState is VideoViewerState.Ready, playing = videoIsPlaying)) chromeShown = true
        if (!videoIsPlaying) {
            chromeAutoHiding = false
            return@LaunchedEffect
        }
        if (chromeVisible && !menuExpanded && windowFocused) {
            delay(VIDEO_CHROME_TIMEOUT_MILLIS)
            chromeAutoHiding = true
            delay(VIDEO_CHROME_AUTO_HIDE_FADE_MILLIS.toLong())
            chromeShown = false
        }
    }
    // Pager and filmstrip key by viewerId, so a duplicate in the source list must never reach them.
    val displayedItems = remember(mediaItems, media) { mediaItems.distinctBy { it.viewerId }.ifEmpty { listOf(media) } }
    val selectedIndex = displayedItems.indexOfFirst { it.viewerId == media.viewerId }.coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = selectedIndex) { displayedItems.size }
    val latestDisplayedItems by rememberUpdatedState(displayedItems)
    val latestOnSelectMedia by rememberUpdatedState(onSelectMedia)
    val pageRule = remember { ViewerPageRule(media.viewerId) }
    LaunchedEffect(media.viewerId, displayedItems) {
        val shown = pagerState.shownKey(pagerState.currentPage)
        val listed = shown != null && displayedItems.any { it.viewerId == shown }
        if (pageRule.moves(media.viewerId, shown, listed)) {
            if (shown != media.viewerId || pagerState.currentPage != selectedIndex) pagerState.scrollToPage(selectedIndex)
        } else {
            // The pages follow their items by themselves unless those went too far in the new list.
            withFrameNanos {}
            val place = displayedItems.indexOfFirst { it.viewerId == shown }
            if (!pagerState.isScrollInProgress && place >= 0 && pagerState.shownKey(pagerState.currentPage).let { it != null && it != shown }) {
                pagerState.scrollToPage(place)
            }
        }
    }
    LaunchedEffect(pagerState) {
        // By item and not by number: in another list the same number is another photo.
        snapshotFlow { if (pagerState.isScrollInProgress) null else pagerState.shownKey(pagerState.settledPage) }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { shown ->
                latestDisplayedItems.firstOrNull { it.viewerId == shown }
                    ?.takeIf { pageRule.settled(shown) }
                    ?.let(latestOnSelectMedia)
            }
    }
    val onPickMedia: (ViewerMedia) -> Unit = {
        pageRule.chosen(it.viewerId)
        latestOnSelectMedia(it)
    }
    val dateLabel = remember(media.timelineSortMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(media.timelineSortMillis))
    }
    // The bottom chrome (scrubber, strip, actions) keeps its own drags: a swipe that starts on it
    // never opens Details or closes the viewer.
    var bottomChromeHeightPx by remember { mutableIntStateOf(0) }
    val latestBottomExcludedPx by rememberUpdatedState(if (chromeVisible) bottomChromeHeightPx.toFloat() else 0f)
    val latestDetailsState by rememberUpdatedState(detailsState)
    val latestOnDetails by rememberUpdatedState(onDetails)
    val latestOnBack by rememberUpdatedState(onBack)
    // Lift the media by half the compact sheet so it stays centred in the space left above it.
    val mediaLiftPx by remember(detailsState) {
        androidx.compose.runtime.derivedStateOf {
            val state = detailsState ?: return@derivedStateOf 0f
            if (state.isSidePanel) 0f else min(state.visiblePx, state.halfPx) / 2f
        }
    }
    // Keyboard: ←/→ page, Esc closes Details then the viewer, I toggles Details, Space plays or
    // pauses, +/- zoom, Delete asks before trashing, F favourites.
    val keyboardFocus = remember { FocusRequester() }
    val coroutineScope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    var viewerSize by remember { mutableStateOf(IntSize.Zero) }
    var topChromeHeightPx by remember { mutableIntStateOf(0) }
    val photoHeadroom = if (viewerHdrPhotos && LocalConfiguration.current.isScreenHdr) {
        (photoState as? PhotoLoadState.Ready)?.hdr?.peakHeadroom ?: 1f
    } else 1f
    val topScrimAlpha = rememberTopScrimAlpha(media.kind, photoState, contentZoomed, viewerSize, topChromeHeightPx, photoHeadroom)
    // A short landscape window (the razr's outer screen on its side) cannot stack the scrubber,
    // filmstrip and action pill under the media, so they share rows and the pill drops its labels.
    val compactChrome = viewerSize.width > viewerSize.height &&
        with(LocalDensity.current) { viewerSize.height.toDp() } < COMPACT_CHROME_MAX_HEIGHT
    val topScrimFade = if (compactChrome) 16.dp else 32.dp
    var deleteKeyConfirmVisible by remember(media.viewerId) { mutableStateOf(false) }
    val deleteKeyLabel = when {
        onDelete != null && deleteActionLabel != null -> deleteActionLabel
        onTrash != null && trashActionLabel == null -> stringResource(R.string.viewer_trash)
        else -> null
    }
    val deleteKeyAction = when {
        onDelete != null && deleteActionLabel != null -> onDelete
        onTrash != null && trashActionLabel == null -> onTrash
        else -> null
    }
    LaunchedEffect(media.viewerId) { runCatching { keyboardFocus.requestFocus() } }
    fun runShortcut(shortcut: ViewerShortcut): Boolean {
        when (shortcut) {
            ViewerShortcut.Previous, ViewerShortcut.Next -> {
                if (contentZoomed || textSelectionActive) return false
                val forward = (shortcut == ViewerShortcut.Next) != (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                val target = pagerState.currentPage + if (forward) 1 else -1
                if (target !in displayedItems.indices) return false
                coroutineScope.launch { pagerState.animateScrollToPage(target) }
            }
            ViewerShortcut.Close -> if (detailsState?.isOpen == true) detailsState.close() else onBack()
            ViewerShortcut.Details -> when {
                detailsState?.isOpen == true -> detailsState.close()
                detailsState != null -> detailsState.open()
                onDetails != null -> onDetails()
                else -> return false
            }
            ViewerShortcut.PlayPause -> {
                val controller = videoController?.takeIf { media.kind == MediaKind.Video } ?: return false
                if (videoIsPlaying) controller.pause() else controller.play()
                chromeInteractionGeneration++
            }
            ViewerShortcut.ZoomIn, ViewerShortcut.ZoomOut -> {
                if ((shortcut == ViewerShortcut.ZoomIn) == contentZoomed) return false
                zoomTapPosition = Offset(viewerSize.width / 2f, viewerSize.height / 2f)
                zoomTapGeneration++
            }
            ViewerShortcut.Trash -> {
                if (deleteKeyAction == null) return false
                deleteKeyConfirmVisible = true
            }
            ViewerShortcut.Favorite -> onToggleFavorite?.invoke() ?: return false
        }
        return true
    }
    if (deleteKeyConfirmVisible && deleteKeyAction != null && deleteKeyLabel != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleteKeyConfirmVisible = false },
            title = {
                Text(stringResource(if (onDelete != null) R.string.viewer_delete_confirm_title else R.string.viewer_trash_confirm_title))
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { deleteKeyConfirmVisible = false; deleteKeyAction() },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(deleteKeyLabel) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { deleteKeyConfirmVisible = false }) {
                    Text(stringResource(R.string.viewer_cancel))
                }
            },
        )
    }
    val haptic = LocalHapticFeedback.current
    // Ends any running hold (speed, mute, scrubbing, slow motion) when the media, controller or viewer goes away.
    val holdController = remember(videoController, slowMotionSession, media.viewerId) {
        videoController?.let { controller ->
            VideoHoldController(
                controller = controller,
                slowMotion = slowMotionSession,
                scope = coroutineScope,
                onSpeedStep = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) },
            )
        }
    }
    DisposableEffect(holdController) { onDispose { holdController?.end() } }
    val sideTaps = rememberViewerSideTaps(pagerState, gestureSettings.tapSidesToChange && !contentZoomed && !textSelectionActive)
    val fingerZoom = remember { ViewerFingerZoom() }
    val dragSeeks = gestureSettings.videoDragToSeek && media.kind == MediaKind.Video && videoController != null && videoDurationMillis > 0L
    fun toggleVideoPlayPause() {
        val controller = videoController?.takeIf { media.kind == MediaKind.Video } ?: return
        val playing = (controller.state.value as? VideoViewerState.Ready)?.isPlaying == true || controller.waiting.value
        if (playing) controller.pause() else controller.play()
        playPausePulse = PlayPausePulse(playing = !playing, generation = (playPausePulse?.generation ?: 0) + 1)
        chromeInteractionGeneration++
    }
    Box(
        modifier.fillMaxSize().background(Color.Black)
            .onSizeChanged { viewerSize = it }
            .focusRequester(keyboardFocus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val key = event.nativeKeyEvent
                val shortcut = viewerShortcutFor(key.keyCode, key.isCtrlPressed, key.isAltPressed, key.isMetaPressed)
                shortcut != null && runShortcut(shortcut)
            }
            .focusable(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(media.viewerId, gestureSettings, contentZoomed, textSelectionActive) {
                    var start = Offset.Zero
                    var totalY = 0f
                    var mode = ViewerDragMode.None
                    var modeChosen = false
                    var sheetFollowing = false
                    val velocityTracker = VelocityTracker()
                    var initialBrightness = 0.5f
                    var initialVolume = 0
                    val maximumVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    detectVerticalDragGestures(
                        onDragStart = { position ->
                            start = position
                            totalY = 0f
                            mode = ViewerDragMode.None
                            modeChosen = false
                            sheetFollowing = false
                            velocityTracker.resetTracking()
                            initialBrightness = activity?.window?.attributes?.screenBrightness
                                ?.takeIf { it >= 0f } ?: 0.5f
                            initialVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        },
                        onVerticalDrag = { change, amount ->
                            totalY += amount
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            if (!modeChosen && amount != 0f) {
                                modeChosen = true
                                val sheet = latestDetailsState
                                val eligible = isViewerSwipeStart(
                                    startX = start.x,
                                    startY = start.y,
                                    width = size.width.toFloat(),
                                    height = size.height.toFloat(),
                                    bottomExcludedPx = latestBottomExcludedPx,
                                    zoomed = contentZoomed,
                                    textSelecting = textSelectionActive,
                                    leftFree = !(if (media.kind == MediaKind.Video) gestureSettings.videoBrightness else gestureSettings.photoBrightness),
                                    rightFree = media.kind != MediaKind.Video || !gestureSettings.videoVolume,
                                )
                                mode = viewerDragMode(
                                    eligible = eligible,
                                    firstDeltaY = amount,
                                    detailsOpen = sheet?.isOpen == true,
                                    swipeUpForDetails = gestureSettings.swipeUpForDetails && (sheet != null || latestOnDetails != null),
                                    swipeDownToClose = gestureSettings.swipeDownToClose,
                                )
                                if (mode == ViewerDragMode.Details && sheet != null && sheet.followsFinger) {
                                    sheetFollowing = true
                                    sheet.beginDrag()
                                }
                            }
                            val fraction = (-totalY / size.height.coerceAtLeast(1)).coerceIn(-1f, 1f)
                            val leftSide = start.x < size.width / 3f
                            val rightSide = start.x > size.width * 2f / 3f
                            when {
                                sheetFollowing -> {
                                    latestDetailsState?.dragBy(-amount)
                                    change.consume()
                                }
                                mode != ViewerDragMode.None -> change.consume()
                                leftSide && ((media.kind == MediaKind.Video && gestureSettings.videoBrightness) || (media.kind != MediaKind.Video && gestureSettings.photoBrightness)) -> {
                                    val value = (initialBrightness + fraction).coerceIn(0.01f, 1f)
                                    activity?.window?.attributes = activity?.window?.attributes?.apply { screenBrightness = value }
                                    gestureFeedback = "☀ ${(value * 100).toInt()}%"
                                    change.consume()
                                }
                                rightSide && media.kind == MediaKind.Video && gestureSettings.videoVolume -> {
                                    val value = (initialVolume + fraction * maximumVolume).toInt().coerceIn(0, maximumVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                                    videoController?.unmute()
                                    gestureFeedback = "♪ ${value * 100 / maximumVolume}%"
                                    change.consume()
                                }
                            }
                        },
                        onDragEnd = {
                            val velocityY = velocityTracker.calculateVelocity().y
                            val sheet = latestDetailsState
                            if (sheetFollowing) {
                                sheet?.endDrag(-velocityY)
                            } else {
                                val result = viewerSwipeResult(mode, totalY, velocityY, size.height.toFloat(), sheet?.isOpen == true)
                                when (result) {
                                    ViewerSwipeResult.OpenDetails -> if (sheet != null) sheet.open() else latestOnDetails?.invoke()
                                    ViewerSwipeResult.CloseDetails -> sheet?.close()
                                    ViewerSwipeResult.CloseViewer -> latestOnBack()
                                    ViewerSwipeResult.None -> Unit
                                }
                            }
                            sheetFollowing = false
                            gestureFeedback = null
                        },
                        onDragCancel = {
                            if (sheetFollowing) latestDetailsState?.endDrag(0f)
                            sheetFollowing = false
                            gestureFeedback = null
                        },
                    )
                }
                .pointerInput(onContentTap, slowMotionSession, videoController, holdController, media.viewerId, gestureSettings) {
                    val isVideo = media.kind == MediaKind.Video && videoController != null
                    fun doubleTapAction(zone: ViewerZone): VideoDoubleTapAction = when {
                        isVideo -> gestureSettings.videoDoubleTapActionFor(zone)
                        media.kind == MediaKind.Video -> VideoDoubleTapAction.None
                        gestureSettings.doubleTapZoom -> VideoDoubleTapAction.Zoom
                        else -> VideoDoubleTapAction.None
                    }
                    fun seek(direction: Int, uptimeMillis: Long) {
                        val step = gestureSettings.videoSkipSeconds
                        videoController?.seekBy(direction * step * 1_000L)
                        seekAccumulation = accumulateSeek(seekAccumulation, direction, uptimeMillis, step)
                    }
                    detectViewerGestures(object : ViewerGestureListener {
                        override val twoFingerTapEnabled: Boolean
                            get() = isVideo && gestureSettings.videoTwoFingerPlayPause

                        override fun onPress(zone: ViewerZone) {
                            // Only a slow-motion zone arms the frame buffer; other holds never need it.
                            if (isVideo && slowMotionSession != null &&
                                gestureSettings.videoHoldActionFor(zone) == VideoHoldAction.SlowMotion
                            ) {
                                slowMotionSession.warmUp(videoController!!.currentPositionMillis())
                            }
                        }

                        override fun onHoldStart(zone: ViewerZone, position: Offset): Boolean {
                            if (!isVideo || holdController == null) return false
                            val started = holdController.start(
                                action = gestureSettings.videoHoldActionFor(zone),
                                settings = gestureSettings,
                                slopPx = viewConfiguration.touchSlop,
                                density = density,
                                widthPx = size.width.toFloat(),
                            )
                            if (started) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            return started
                        }

                        override fun onHoldMove(delta: Offset) { holdController?.move(delta) }

                        override fun onHoldEnd() { holdController?.end() }

                        override fun resolveTap(position: Offset, zone: ViewerZone, uptimeMillis: Long) =
                            // Photos have nothing at their sides to double tap for, so the next one comes at once.
                            if (!isVideo && sideTaps.side(position.x, size.width.toFloat(), density) != 0) ViewerTapResolution.Immediate
                            else tapResolution(doubleTapAction(zone), seekAccumulation, uptimeMillis)

                        override fun onTap(position: Offset, zone: ViewerZone, uptimeMillis: Long) {
                            if (sideTaps.onTap(position.x, size.width.toFloat(), density, uptimeMillis)) return
                            // A tap during the auto-hide fade keeps the chrome instead of hiding it.
                            if (chromeAutoHiding && currentChromeVisible) chromeInteractionGeneration++ else chromeShown = !chromeShown
                            onContentTap()
                        }

                        override fun onRepeatTap(zone: ViewerZone, uptimeMillis: Long) =
                            seek(doubleTapAction(zone).seekDirection(), uptimeMillis)

                        override fun onDoubleTap(position: Offset, zone: ViewerZone, uptimeMillis: Long) {
                            when (doubleTapAction(zone)) {
                                VideoDoubleTapAction.None -> Unit
                                // The media is lifted while the details are open.
                                VideoDoubleTapAction.Zoom -> { zoomTapPosition = position + Offset(0f, mediaLiftPx); zoomTapGeneration++ }
                                VideoDoubleTapAction.SeekBack -> seek(-1, uptimeMillis)
                                VideoDoubleTapAction.SeekForward -> seek(1, uptimeMillis)
                                VideoDoubleTapAction.PlayPause -> toggleVideoPlayPause()
                            }
                        }

                        override fun onTwoFingerTap() = toggleVideoPlayPause()

                        override fun canFingerZoom(zone: ViewerZone) =
                            gestureSettings.oneFingerZoom && doubleTapAction(zone) == VideoDoubleTapAction.Zoom

                        override fun onFingerZoom(focus: Offset, dy: Float) =
                            fingerZoom.zoomBy(focus + Offset(0f, mediaLiftPx), Offset(size.width / 2f, size.height / 2f), fingerZoomFactor(dy, density))

                        override fun onFingerZoomEnd() = fingerZoom.end(Offset(size.width / 2f, size.height / 2f))
                    })
                }
                .viewerSideTapRun(sideTaps)
                .viewerDragToSeek(
                    enabled = dragSeeks && !contentZoomed,
                    key = media.viewerId,
                    positionMillis = displayedVideoPositionMillis,
                    durationMillis = videoDurationMillis,
                    onSeek = {
                        seekVideoFromScrubber(it)
                        gestureFeedback = "${formatVideoTime(it)} / ${formatVideoTime(videoDurationMillis)}"
                    },
                    onEnd = { finishVideoScrub(); gestureFeedback = null },
                ),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = !contentZoomed && !textSelectionActive && holdController?.isActive != true && !dragSeeks,
                key = { displayedItems[it].viewerId },
                modifier = (if (dragSeeks) Modifier.viewerPageActions(sideTaps) else Modifier)
                    .fillMaxSize().graphicsLayer { translationY = -mediaLiftPx }
                    .onGloballyPositioned { coordinates ->
                        val bounds = coordinates.boundsInWindow()
                        videoBounds = PipRect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
                    },
            ) { page ->
                val pageMedia = displayedItems[page]
                if (pageMedia.viewerId == media.viewerId) {
                    if (media.kind == MediaKind.Video) {
                        VideoSurface(
                            controller = videoController,
                            state = videoState,
                            poster = {
                                MediaThumbnail(
                                    media = media,
                                    thumbnailLoader = thumbnailLoader,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit,
                                    backgroundColor = Color.Black,
                                )
                            },
                            aspectRatio = if (media.width > 0 && media.height > 0) {
                                media.width.toFloat() / media.height.toFloat()
                            } else null,
                            settings = gestureSettings,
                            zoomTapPosition = zoomTapPosition,
                            zoomTapGeneration = zoomTapGeneration,
                            onZoomedChange = { contentZoomed = it },
                            fingerZoom = fingerZoom,
                        )
                    } else {
                        // A mouse or stylus drags the photo out to another app while it is not zoomed; touch keeps swipe and zoom.
                        val dragMedia = media as? TimelineMedia
                        Box(
                            Modifier.fillMaxSize().let { base ->
                                val key = media.mediaKey
                                if (key == null) base else base.mediaDragOut(
                                    key = key,
                                    kind = media.kind,
                                    selected = false,
                                    thumbnail = (photoState as? PhotoLoadState.Thumbnail)?.bitmap,
                                    enabled = !contentZoomed && !textSelectionActive &&
                                        dragMedia?.isTrashed != true && dragMedia?.isHiddenOverlay != true,
                                    touchAllowed = false,
                                )
                            },
                        ) {
                            PhotoSurface(
                                state = photoState,
                                settings = gestureSettings,
                                zoomTapPosition = zoomTapPosition,
                                zoomTapGeneration = zoomTapGeneration,
                                onZoomedChange = { contentZoomed = it },
                                textRecognizer = textRecognizer,
                                onTextSelectionActiveChange = { textSelectionActive = it },
                                onZoomChanged = onPhotoZoomChanged,
                                qrOutline = selectedQr,
                                photoSize = IntSize(media.width, media.height),
                                fingerZoom = fingerZoom,
                            )
                        }
                    }
                } else {
                    val adjacentPhoto = pageMedia.mediaKey?.let(adjacentPhotoStates::get)
                    if (pageMedia.kind == MediaKind.Image && adjacentPhoto != null) {
                        AdjacentPhotoSurface(adjacentPhoto, gestureSettings.panoramaOpeningZoom())
                    } else {
                        MediaThumbnail(
                            media = pageMedia,
                            thumbnailLoader = thumbnailLoader,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                            backgroundColor = Color.Black,
                            panoramaMaxZoom = gestureSettings.panoramaOpeningZoom().takeIf { pageMedia.kind == MediaKind.Image },
                        )
                    }
                }
            }
        }
        if (media.kind == MediaKind.Video) {
            // A video that failed has no picture to dim, and the dimming would grey out what is offered about it.
            ViewerChromeScrim(visible = chromeVisible && videoState !is VideoViewerState.Failure, modifier = Modifier.graphicsLayer { alpha = chromeAutoHideAlpha })
        }
        // Centred in the space the bars leave free, so it never sits on the scrubber.
        val centreOffset = { (if (compactChrome) (topChromeHeightPx - bottomChromeHeightPx) / 2f else 0f) - mediaLiftPx }
        if (media.kind == MediaKind.Video) {
            VideoWaitingIndicator(videoWaiting, Modifier.align(Alignment.Center).graphicsLayer { translationY = centreOffset() })
        }
        if (media.kind == MediaKind.Video && videoController != null && !stripSeeksVideo) {
            VideoPlaybackControl(
                waiting = videoWaiting,
                controller = videoController,
                state = videoState,
                visible = chromeVisible,
                onInteraction = { chromeInteractionGeneration++ },
                modifier = Modifier.align(Alignment.Center).graphicsLayer {
                    alpha = chromeAutoHideAlpha
                    translationY = centreOffset()
                },
            )
        }
        if (media.kind == MediaKind.Video && longServerWait && videoState !is VideoViewerState.Failure && !inPip) {
            // Its top edge sits just under the 92 dp ring, however many lines the text takes; in a short window it moves
            // up rather than touch the controls at the bottom.
            ServerWaitingText(
                tight = compactChrome,
                modifier = Modifier.align(Alignment.Center).graphicsLayer {
                    val under = centreOffset() + size.height / 2f + 56.dp.toPx()
                    val highest = viewerSize.height / 2f - bottomChromeHeightPx - size.height / 2f
                    // Never onto the ring, which ends 46 dp under the centre.
                    val underRing = centreOffset() + size.height / 2f + 46.dp.toPx()
                    translationY = if (chromeVisible) maxOf(minOf(under, highest), underRing) else under
                },
            )
        }
        ViewerEndHint(sideTaps.endHint)
        gestureFeedback?.let { feedback ->
            Text(
                feedback,
                color = GalleryOverlayTokens.Content,
                modifier = Modifier.align(Alignment.Center)
                    .background(GalleryOverlayTokens.FeedbackSurface, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        SlowMotionOverlay(
            state = slowMotionState,
            saveProgress = slowMotionSaveProgress,
            onSave = { clip ->
                // The export needs its own 4K decoder and encoder; a buffer still rendering beside the
                // player exhausts the hardware codecs and the export dies with NO_MEMORY.
                slowMotionSession?.suspendBuffering()
                onSaveSlowMotionClip(clip)
            },
            onDismiss = { slowMotionSession?.discardSavedClip() },
            onCancelSave = onCancelSlowMotionSave,
        )
        if (media.kind == MediaKind.Video) {
            FastHoldPill(holdController?.fastIndicator)
            SeekAccumulationIndicator(seekAccumulation)
            PlayPausePulseIndicator(playPausePulse)
        }
        // A short window has no room for a row of its own, so the actions join the top bar there.
        val actionPill = @Composable { pillModifier: Modifier ->
            ViewerActionPill(
                onShare = onShare,
                onEdit = onEdit,
                onToggleFavorite = onToggleFavorite,
                isFavorite = isFavorite,
                // Trash and delete sit in the pill, as in Google Photos, not in the ⋮ menu.
                onRestore = onTrash.takeIf { trashActionLabel != null },
                restoreLabel = trashActionLabel,
                onDelete = deleteKeyAction,
                deleteLabel = deleteKeyLabel,
                compact = compactChrome,
                modifier = pillModifier,
            )
        }
        GalleryAnimatedVisibility(
            visible = chromeVisible,
            edge = GalleryMotionEdge.Top,
            modifier = Modifier.align(Alignment.TopCenter).graphicsLayer { alpha = chromeAutoHideAlpha },
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .onSizeChanged { topChromeHeightPx = it.height }
                    .viewerTopScrim(alpha = { topScrimAlpha.value }, fade = topScrimFade)
                    .windowInsetsPadding(viewerTopInsets())
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = topScrimFade),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val backLabel = stringResource(R.string.viewer_back)
                ViewerTooltip(backLabel, ViewerShortcutKeys.Back) {
                    GalleryExpressiveIconButton(onClick = onBack) {
                        Icon(GalleryIcons.Back, contentDescription = backLabel, tint = GalleryOverlayTokens.Content)
                    }
                }
                Text(
                    dateLabel,
                    Modifier.weight(1f).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = GalleryOverlayTokens.Content,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (compactChrome) actionPill(Modifier)
                if (outerDisplayActive && onStopOuterDisplay != null) {
                    SharingIndicator(onStop = onStopOuterDisplay)
                }
                // Icon-only so a long localized label cannot squeeze the date.
                if (onMotionPhoto != null && motionPhotoLabel != null) {
                    ViewerTooltip(motionPhotoLabel, null) {
                        androidx.compose.material3.FilledTonalIconButton(onClick = onMotionPhoto) {
                            Icon(GalleryIcons.Play, contentDescription = motionPhotoLabel)
                        }
                    }
                }
                onCast?.let { openCast ->
                    val castLabel = stringResource(R.string.viewer_cast)
                    ViewerTooltip(castLabel, null) {
                        GalleryExpressiveIconButton(onClick = openCast) {
                            Icon(androidx.compose.material.icons.Icons.Outlined.Cast, contentDescription = castLabel, tint = GalleryOverlayTokens.Content)
                        }
                    }
                }
                onDetails?.let { openDetails ->
                    val detailsLabel = stringResource(R.string.viewer_details)
                    ViewerTooltip(detailsLabel, ViewerShortcutKeys.Details) {
                        GalleryExpressiveIconButton(onClick = openDetails) {
                            Icon(GalleryIcons.Info, contentDescription = detailsLabel, tint = GalleryOverlayTokens.Content)
                        }
                    }
                }
                Box {
                    GalleryExpressiveIconButton(onClick = { menuExpanded = true }) {
                        Icon(GalleryIcons.More, contentDescription = stringResource(R.string.viewer_more), tint = GalleryOverlayTokens.Content)
                    }
                    GalleryDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        onDetails?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.viewer_details),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryIcons.Info,
                        ) }
                        onShareSanitized?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.viewer_share_private),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryIcons.Lock,
                        ) }
                        onPrint?.takeIf { media.kind == MediaKind.Image }?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.viewer_print),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryMenuIcons.Print,
                        ) }
                        onSaveFrame?.takeIf { media.kind == MediaKind.Video && videoController != null && !stripSeeksVideo }?.let { action ->
                            GalleryMenuItem(
                                text = stringResource(R.string.viewer_save_frame),
                                onClick = { menuExpanded = false; action(videoController!!.currentPositionMillis()) },
                                icon = GalleryIcons.Camera,
                                enabled = videoState is VideoViewerState.Ready && !videoIsPlaying,
                                testTag = "viewer-save-frame",
                            )
                        }
                        filmstripSource?.let { ready ->
                            GalleryMenuItem(
                                text = stringResource(R.string.viewer_playback_speed_value, PlaybackSpeedOptions.label(ready.playbackSpeed)),
                                onClick = { menuExpanded = false; speedSheetOpen = true },
                                icon = GalleryIcons.Speed,
                                testTag = "viewer-playback-speed",
                            )
                            if (ready.tracks.hasChoice || onAddSubtitleFile != null) {
                                GalleryMenuItem(
                                    text = stringResource(R.string.viewer_tracks),
                                    onClick = { menuExpanded = false; tracksSheetOpen = true },
                                    icon = GalleryIcons.Subtitles,
                                    testTag = "viewer-tracks",
                                )
                            }
                        }
                        onSlideshow?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.slideshow_menu),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryIcons.Play,
                            testTag = "viewer-slideshow",
                        ) }
                        onShowOnOuterDisplay?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.viewer_show_on_outer_screen),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryMenuIcons.ShowOnOuterDisplay,
                        ) }
                        onFaceToFace?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.viewer_face_to_face),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryMenuIcons.FaceToFace,
                        ) }
                        if (onRename != null || onCopy != null || onMove != null || onSetAs != null || onOpenWith != null || onRepairDate != null || onEditLocation != null) {
                            GalleryMenuDivider()
                        }
                        onRename?.let { action -> GalleryMenuItem(text = stringResource(R.string.viewer_rename), onClick = { menuExpanded = false; action() }, icon = GalleryIcons.Rename) }
                        onCopy?.let { action -> GalleryMenuItem(text = downloadLabel ?: stringResource(R.string.viewer_copy_to), onClick = { menuExpanded = false; action() }, icon = if (downloadLabel != null) GalleryIcons.Download else GalleryIcons.ContentCopy) }
                        onMove?.let { action -> GalleryMenuItem(text = stringResource(R.string.viewer_move_to), onClick = { menuExpanded = false; action() }, icon = GalleryIcons.DriveFileMove) }
                        onSetAs?.takeIf { media.kind == MediaKind.Image }?.let { action -> GalleryMenuItem(text = stringResource(R.string.viewer_set_as), onClick = { menuExpanded = false; action() }, icon = GalleryMenuIcons.SetAsWallpaper) }
                        onOpenWith?.let { action -> GalleryMenuItem(text = stringResource(R.string.viewer_open_with), onClick = { menuExpanded = false; action() }, icon = GalleryIcons.OpenInNew) }
                        onRepairDate?.let { action -> GalleryMenuItem(text = stringResource(R.string.viewer_repair_date), onClick = { menuExpanded = false; action() }, icon = GalleryMenuIcons.EditDate) }
                        onEditLocation?.let { action -> GalleryMenuItem(text = stringResource(R.string.viewer_edit_location), onClick = { menuExpanded = false; action() }, icon = GalleryMenuIcons.EditLocation) }
                        if (onMoveToPrivate != null || (onArchive != null && archiveActionLabel != null)) GalleryMenuDivider()
                        onMoveToPrivate?.let { action -> GalleryMenuItem(
                            text = stringResource(R.string.viewer_move_to_private),
                            onClick = { menuExpanded = false; action() },
                            icon = GalleryIcons.Lock,
                        ) }
                        if (onArchive != null && archiveActionLabel != null) {
                            GalleryMenuItem(
                                text = archiveActionLabel,
                                onClick = { menuExpanded = false; onArchive() },
                                icon = GalleryIcons.Archive,
                            )
                        }
                    }
                }
            }
        }
        if (chromeVisible) androidx.compose.foundation.layout.Column(
            Modifier.align(Alignment.TopCenter).graphicsLayer { alpha = chromeAutoHideAlpha }
                .padding(top = with(LocalDensity.current) { (topChromeHeightPx.toDp() - topScrimFade).coerceAtLeast(0.dp) } + 4.dp)
                .padding(horizontal = 16.dp),
        ) { LocalViewerStatus.current() }
        MainPhotoChip(
            visible = chromeVisible && stack != null && stack.stack.main == media.mediaKey && !contentZoomed && !textSelectionActive,
            modifier = Modifier.align(Alignment.TopCenter)
                .padding(top = with(LocalDensity.current) { (topChromeHeightPx.toDp() - topScrimFade).coerceAtLeast(0.dp) } + 4.dp),
        )
        GalleryAnimatedVisibility(
            visible = chromeVisible,
            edge = GalleryMotionEdge.Bottom,
            modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = chromeAutoHideAlpha },
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .onSizeChanged { bottomChromeHeightPx = it.height }
                    .viewerBottomScrim()
                    .windowInsetsPadding(viewerBottomInsets())
                    .padding(top = if (compactChrome) 8.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                var searchMatchDismissed by remember(media.viewerId) { mutableStateOf(false) }
                if (searchMatch != null && !searchMatchDismissed && !contentZoomed && !textSelectionActive) {
                    ViewerSearchMatchChip(searchMatch, onDismiss = { searchMatchDismissed = true })
                }
                // Chips for what the photo holds sit just above the strip and actions; they step aside while zoomed.
                ViewerChipRow(visible = (qrCodes.isNotEmpty() || detectedText != null || sphere.available) && !contentZoomed && !textSelectionActive) {
                    if (sphere.available) SphereChip(onClick = { videoController?.pause(); sphere.open = true })
                    detectedText?.let { TextChip(onClick = { textSheetOpen = true }) }
                    qrCodes.forEach { code -> QrChip(code, onClick = { selectedQr = code }) }
                }
                repair?.status?.invoke()
                val barVisibility = VideoBarVisibility.of(
                    isVideo = media.kind == MediaKind.Video,
                    isPlaying = videoIsPlaying,
                    hasSaveFrame = onSaveFrame != null,
                    videoReady = videoState is VideoViewerState.Ready,
                    stripSeeks = stripSeeksVideo,
                )
                val stripControls = stripSeeksVideo && videoController != null &&
                    (filmstripSource != null || videoState is VideoViewerState.Loading)
                if (stripControls) {
                    FilmstripControls(
                        positionMillis = displayedVideoPositionMillis,
                        durationMillis = filmstripSource?.durationMillis ?: media.durationMillis,
                        loadedMillis = videoLoadedMillis,
                        isPlaying = videoIsPlaying && !videoScrubbing,
                        isMuted = filmstripSource?.isMuted == true,
                        playbackSpeed = filmstripSource?.playbackSpeed ?: playbackSpeed,
                        loopActive = filmstripSource?.abLoop?.isActive == true,
                        onPlayPause = {
                            chromeInteractionGeneration++
                            if (videoScrubbing) {
                                // Playing starts from where the strip is, not from where it would have stopped.
                                filmstripStopRequest++
                                finishVideoScrub()
                                videoController.play()
                            } else if (videoIsPlaying) {
                                videoController.pause()
                            } else {
                                videoController.play()
                            }
                        },
                        onMuteToggle = {
                            chromeInteractionGeneration++
                            val mute = filmstripSource?.isMuted != true
                            if (mute) videoController.mute() else videoController.unmute()
                            onMuteToggle(mute)
                        },
                        onOpenSpeed = { chromeInteractionGeneration++; speedSheetOpen = true },
                        skipSeconds = gestureSettings.videoSkipSeconds.takeIf { gestureSettings.videoTapTimesToSkip },
                        onSkip = ::skipFromTime,
                        onSaveFrame = onSaveFrame?.let { save ->
                            { chromeInteractionGeneration++; save(videoController.currentPositionMillis()) }
                        },
                        saveFrameEnabled = !videoScrubbing,
                        enabled = filmstripSource != null,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                androidx.compose.animation.AnimatedVisibility(visible = barVisibility.showFilmstrip && stack == null) {
                    ViewerFilmstrip(
                        items = displayedItems,
                        selectedIndex = selectedIndex,
                        thumbnailLoader = thumbnailLoader,
                        onSelectMedia = onPickMedia,
                        video = filmstripVideo,
                        compact = compactChrome,
                    )
                }
                PhotoStackStrip(stack, media.mediaKey, thumbnailLoader, onPickMedia, compact = compactChrome)
                // Below the strip, which comes and goes with the playback: the bar has to stay under the finger.
                if (!stripControls && media.kind == MediaKind.Video && videoDurationMillis > 0L && videoController != null) {
                    VideoScrubberRow(
                        positionMillis = displayedVideoPositionMillis,
                        durationMillis = videoDurationMillis,
                        loadedMillis = videoLoadedMillis,
                        abLoop = (videoState as? VideoViewerState.Ready)?.abLoop ?: AbLoop.None,
                        onScrub = ::seekVideoFromScrubber,
                        onScrubFinished = ::finishVideoScrub,
                        skipSeconds = gestureSettings.videoSkipSeconds.takeIf { gestureSettings.videoTapTimesToSkip },
                        onSkip = ::skipFromTime,
                        muteButton = {
                            VideoPlaybackSpeedControl(
                                controller = videoController,
                                state = videoState,
                                onInteraction = { chromeInteractionGeneration++ },
                                onPlaybackSpeedChange = onPlaybackSpeedChange,
                                onEnterPip = enterPip?.let { enter -> { chromeInteractionGeneration++; enter() } },
                            )
                            VideoTrackPickerControl(
                                controller = videoController,
                                state = videoState,
                                onInteraction = { chromeInteractionGeneration++ },
                                onAddSubtitleFile = onAddSubtitleFile,
                            )
                            if (onSaveFrame != null && barVisibility.showSaveFrame) {
                                val saveFrameLabel = stringResource(R.string.viewer_save_frame)
                                GalleryExpressiveIconButton(
                                    onClick = {
                                        chromeInteractionGeneration++
                                        onSaveFrame(videoController.currentPositionMillis())
                                    },
                                    modifier = Modifier.testTag("viewer-save-frame-button"),
                                ) {
                                    Icon(GalleryIcons.Camera, contentDescription = saveFrameLabel, tint = GalleryOverlayTokens.Content)
                                }
                            }
                            VideoMuteButton(
                                controller = videoController,
                                state = videoState,
                                onInteraction = { chromeInteractionGeneration++ },
                                onMuteToggle = onMuteToggle,
                            )
                        },
                    )
                }
                if (compactChrome) {
                    Spacer(Modifier.height(4.dp))
                } else {
                    actionPill(Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
        if (videoController != null && filmstripSource != null) {
            if (speedSheetOpen) {
                VideoPlaybackSpeedSheet(
                    controller = videoController,
                    ready = filmstripSource,
                    onPlaybackSpeedChange = onPlaybackSpeedChange,
                    onDismiss = { speedSheetOpen = false; chromeInteractionGeneration++ },
                    onEnterPip = enterPip,
                )
            }
            if (tracksSheetOpen) {
                VideoTrackPickerSheet(
                    controller = videoController,
                    ready = filmstripSource,
                    onAddSubtitleFile = onAddSubtitleFile,
                    onDismiss = { tracksSheetOpen = false; chromeInteractionGeneration++ },
                )
            }
        }
        selectedQr?.let { code -> QrCodeSheet(code, onDismiss = { selectedQr = null }) }
        ViewerSphereHost(sphere)
        detectedText?.takeIf { textSheetOpen }?.let { text ->
            TextInPhotoPanel(
                text,
                drawable = (photoState as? PhotoLoadState.Ready)?.drawable,
                recognizer = textRecognizer,
                onDismiss = { textSheetOpen = false },
                onSearch = onSearchText,
            )
        }
    }
}

/**
 * The immersive video row: elapsed time, a thin seek bar, total time and mute.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun VideoScrubberRow(
    positionMillis: Long,
    durationMillis: Long,
    abLoop: AbLoop,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
    muteButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** Up to where a video of a server is loaded; null when all of it is here. */
    loadedMillis: Long? = null,
    /** How far a tap on the times skips, back on the first and forward on the second; null when it does not. */
    skipSeconds: Int? = null,
    onSkip: (Int) -> Unit = {},
) {
    if (durationMillis <= 0L) return
    val position = positionMillis.coerceIn(0L, durationMillis)
    val timeStyle = MaterialTheme.typography.labelMedium.copy(
        fontFeatureSettings = "tnum",
        color = GalleryOverlayTokens.Content,
    )
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoTimeLabel(formatVideoTime(position), timeStyle, back = true, skipSeconds, onSkip)
        val colors = SliderDefaults.colors(
            thumbColor = GalleryOverlayTokens.Content,
            activeTrackColor = GalleryOverlayTokens.Content,
            inactiveTrackColor = GalleryOverlayTokens.Content.copy(alpha = 0.35f),
        )
        val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Box(
            // At the start and at the end the handle reaches past the bar, where the finger would move the photo instead.
            Modifier.weight(1f)
                .scrubFromEdges(ScrubberEdge) { fraction -> if (fraction == null) onScrubFinished() else onScrub((durationMillis * fraction).toLong()) }
                .padding(horizontal = ScrubberEdge),
            contentAlignment = Alignment.Center,
        ) {
        Slider(
            value = position.toFloat() / durationMillis.toFloat(),
            onValueChange = { fraction -> onScrub((durationMillis.toFloat() * fraction).toLong()) },
            onValueChangeFinished = onScrubFinished,
            valueRange = 0f..1f,
            colors = colors,
            interactionSource = interactionSource,
            thumb = {
                SliderDefaults.Thumb(
                    interactionSource = interactionSource,
                    colors = colors,
                    thumbSize = androidx.compose.ui.unit.DpSize(4.dp, 20.dp),
                )
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.height(4.dp).loadedPart(loadedMillis, durationMillis),
                    colors = colors,
                    drawStopIndicator = null,
                    thumbTrackGapSize = 4.dp,
                )
            },
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = 40.dp)
                .testTag(VIDEO_LEGACY_SEEK_BAR_TEST_TAG),
        )
        // The bar alone sets the height; markers that filled the free height would push the row up the screen.
        AbLoopMarkers(abLoop, durationMillis, Modifier.matchParentSize())
        }
        VideoTimeLabel(formatVideoTime(durationMillis), timeStyle, back = false, skipSeconds, onSkip)
        muteButton()
    }
}

/** A video that waits for more of itself. Around the play button, which stays as it is and can be used. */
@Composable
internal fun VideoWaitingIndicator(waiting: Boolean, modifier: Modifier = Modifier) {
    // Not for the moment that any video takes, which would only flicker.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) delay(WAITING_DELAY_MILLIS)
        shown = waiting
    }
    if (!shown || !waiting) return
    val description = stringResource(R.string.viewer_video_waiting)
    androidx.compose.material3.CircularProgressIndicator(
        modifier = modifier.size(92.dp).testTag("viewer-video-waiting").semantics {
            contentDescription = description
            liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
        },
        color = GalleryOverlayTokens.Content,
        trackColor = GalleryOverlayTokens.ControlSurface,
    )
}

/** Under the spinner of a video of a server that is taking long. Readable over any picture. */
@Composable
private fun ServerWaitingText(modifier: Modifier = Modifier, tight: Boolean = false) {
    Text(
        stringResource(R.string.viewer_waiting_for_server),
        modifier = modifier
            .padding(horizontal = 24.dp)
            .background(GalleryOverlayTokens.TimelineSurface, RoundedCornerShape(16.dp))
            // A short window has just the room between the ring and the controls, even with large text.
            .padding(horizontal = 12.dp, vertical = if (tight) 0.dp else 6.dp)
            .testTag("viewer-server-waiting")
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
        color = GalleryOverlayTokens.Content,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
}

/** Draws under a bar how much of a video of a server is loaded, between what was played and what is missing. */
internal fun Modifier.loadedPart(loadedMillis: Long?, durationMillis: Long): Modifier =
    if (loadedMillis == null || durationMillis <= 0) this
    else drawBehind {
        val part = (loadedMillis.toFloat() / durationMillis).coerceIn(0f, 1f) * size.width
        val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - part else 0f
        drawRoundRect(
            GalleryOverlayTokens.Content.copy(alpha = 0.45f), Offset(left, 0f),
            androidx.compose.ui.geometry.Size(part, size.height), androidx.compose.ui.geometry.CornerRadius(size.height / 2),
        )
    }

private const val WAITING_DELAY_MILLIS = 300L
private const val LOADED_STEP_MILLIS = 500L

/** Landscape windows shorter than this get the compact chrome. */
private val COMPACT_CHROME_MAX_HEIGHT = 480.dp

/** The small picture of [media], from memory at once or null until it is read. */
@Composable
internal fun rememberMediaThumbnail(media: ViewerMedia, thumbnailLoader: ThumbnailLoader?): android.graphics.Bitmap? =
    rememberMediaPicture(media, thumbnailLoader).bitmap

/** The same, telling a picture that cannot be read from one still being read. */
@Composable
internal fun rememberMediaPicture(media: ViewerMedia, thumbnailLoader: ThumbnailLoader?): com.librestatic.lightforge.core.designsystem.MediaTilePicture {
    val request = remember(media.mediaKey, media.generationModified) {
        media.mediaKey?.let { ThumbnailRequest(it, media.generationModified, 320, 320) }
    }
    val picture by produceState(
        initialValue = com.librestatic.lightforge.core.designsystem.MediaTilePicture(request?.let { thumbnailLoader?.cached(it) }),
        media.mediaKey,
        media.generationModified,
        thumbnailLoader,
    ) {
        if (value.bitmap == null && thumbnailLoader != null && request != null) {
            value = try { value.copy(bitmap = thumbnailLoader.load(request)) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { value.copy(failed = true) }
        }
    }
    return picture
}

@Composable
internal fun MediaThumbnail(
    media: ViewerMedia,
    thumbnailLoader: ThumbnailLoader?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    backgroundColor: Color? = null,
    /** Set to show a panorama the way the viewer opens it (see [widePanoramaPlacement]). */
    panoramaMaxZoom: Float? = null,
) {
    val resolvedBackgroundColor = backgroundColor ?: MaterialTheme.colorScheme.surfaceVariant
    val current = rememberMediaThumbnail(media, thumbnailLoader)
    if (current == null) {
        Box(modifier.background(resolvedBackgroundColor))
    } else {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier.background(resolvedBackgroundColor).then(
                Modifier.widePanoramaPlacement(current.width, current.height, panoramaMaxZoom),
            ),
        )
    }
}

@Composable
private fun AdjacentPhotoSurface(state: PhotoLoadState.Ready, panoramaMaxZoom: Float?) {
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(android.graphics.Color.BLACK)
            }
        },
        update = { imageView -> imageView.setImageDrawable(state.drawable) },
        modifier = Modifier.fillMaxSize().background(Color.Black)
            .widePanoramaPlacement(state.drawable.intrinsicWidth, state.drawable.intrinsicHeight, panoramaMaxZoom),
    )
}

@Composable
private fun PhotoSurface(
    state: PhotoLoadState?,
    settings: GestureSettings,
    zoomTapPosition: Offset,
    zoomTapGeneration: Int,
    onZoomedChange: (Boolean) -> Unit,
    textRecognizer: ViewerTextRecognizer?,
    onTextSelectionActiveChange: (Boolean) -> Unit,
    onZoomChanged: ((SharedZoom) -> Unit)? = null,
    qrOutline: QrViewerCode? = null,
    photoSize: IntSize = IntSize.Zero,
    fingerZoom: ViewerFingerZoom? = null,
) {
    val reducedMotion = rememberGalleryReducedMotion()
    val motionScheme = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = state,
        contentKey = { current ->
            when (current) {
                is PhotoLoadState.Thumbnail -> "thumbnail"
                is PhotoLoadState.Ready -> "ready"
                is PhotoLoadState.Error -> "error"
                null -> "loading"
            }
        },
        transitionSpec = {
            val immediateThumbnailUpgrade = initialState is PhotoLoadState.Thumbnail &&
                (targetState as? PhotoLoadState.Ready)?.thumbnailTransition == PhotoPreviewTransition.Immediate
            if (reducedMotion || immediateThumbnailUpgrade) {
                EnterTransition.None togetherWith ExitTransition.None
            } else if (initialState is PhotoLoadState.Thumbnail && targetState is PhotoLoadState.Ready) {
                // The small picture stays whole under the sharp one: fading both dips to black in between.
                fadeIn(motionScheme.defaultEffectsSpec()) togetherWith ExitTransition.KeepUntilTransitionsFinished
            } else {
                fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                    fadeOut(motionScheme.fastEffectsSpec())
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { current ->
        PhotoSurfaceState(
            state = current,
            settings = settings,
            zoomTapPosition = zoomTapPosition,
            zoomTapGeneration = zoomTapGeneration,
            onZoomedChange = onZoomedChange,
            textRecognizer = textRecognizer,
            onTextSelectionActiveChange = onTextSelectionActiveChange,
            onZoomChanged = onZoomChanged,
            qrOutline = qrOutline,
            photoSize = photoSize,
            fingerZoom = fingerZoom,
        )
    }
}

@Composable
private fun PhotoSurfaceState(
    state: PhotoLoadState?,
    settings: GestureSettings,
    zoomTapPosition: Offset,
    zoomTapGeneration: Int,
    onZoomedChange: (Boolean) -> Unit,
    textRecognizer: ViewerTextRecognizer?,
    onTextSelectionActiveChange: (Boolean) -> Unit,
    onZoomChanged: ((SharedZoom) -> Unit)? = null,
    qrOutline: QrViewerCode? = null,
    /** The size of the file, which the picture on screen may not have. */
    photoSize: IntSize = IntSize.Zero,
    fingerZoom: ViewerFingerZoom? = null,
) {
    when (state) {
        is PhotoLoadState.Thumbnail -> Image(
            bitmap = state.bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.viewer_photo_description),
            modifier = Modifier.fillMaxSize().background(Color.Black)
                .widePanoramaPlacement(state.bitmap.width, state.bitmap.height, settings.panoramaOpeningZoom()),
            contentScale = ContentScale.Fit,
        )
        is PhotoLoadState.Ready -> {
            val scope = rememberCoroutineScope()
            var containerSize by remember(state.drawable) { mutableStateOf(IntSize.Zero) }
            val description = stringResource(R.string.viewer_photo_description)
            val density = LocalDensity.current
            // "Rotate photos": a view-only two-finger turn that snaps to quarter turns; the
            // snapped photo is refitted to the screen with its sides swapped.
            val rotation = remember(state.drawable) { Animatable(0f) }
            var snappedRotation by remember(state.drawable) { mutableFloatStateOf(0f) }
            val rotationFit = remember(state.drawable) { Animatable(1f) }
            val zoom = remember(state.drawable) {
                ZoomPanState(
                    density = density,
                    maxOffsets = { candidateScale ->
                        // After a quarter turn the photo shows with swapped sides, refitted.
                        val quarter = isQuarterTurn(snappedRotation)
                        val drawableWidth = state.drawable.intrinsicWidth.coerceAtLeast(1).toFloat()
                        val drawableHeight = state.drawable.intrinsicHeight.coerceAtLeast(1).toFloat()
                        val intrinsicWidth = if (quarter) drawableHeight else drawableWidth
                        val intrinsicHeight = if (quarter) drawableWidth else drawableHeight
                        val width = containerSize.width.toFloat().coerceAtLeast(1f)
                        val height = containerSize.height.toFloat().coerceAtLeast(1f)
                        val fit = min(width / intrinsicWidth, height / intrinsicHeight)
                        val displayedWidth = intrinsicWidth * fit * candidateScale
                        val displayedHeight = intrinsicHeight * fit * candidateScale
                        Offset(
                            ((displayedWidth - width) / 2f).coerceAtLeast(0f),
                            ((displayedHeight - height) / 2f).coerceAtLeast(0f),
                        )
                    },
                )
            }
            // What a double tap fills a panorama to, and how it opens when the setting asks for it (see WidePanoramaPolicy).
            val panoramaOpeningZoom = settings.panoramaOpeningZoom()
            val fillScale = WidePanoramaPolicy.fillScale(
                state.drawable.intrinsicWidth.toFloat(),
                state.drawable.intrinsicHeight.toFloat(),
                containerSize.width.toFloat(),
                containerSize.height.toFloat(),
                settings.photoMaxZoom,
            )
            val latestFillScale by rememberUpdatedState(fillScale)
            var panoramaPlaced by remember(state.drawable) { mutableStateOf(false) }
            LaunchedEffect(state.drawable, fillScale) {
                if (panoramaPlaced || fillScale <= 1f || panoramaOpeningZoom == null) return@LaunchedEffect
                zoom.snapToLeadingEdge(fillScale, settings.photoMaxZoom)
                panoramaPlaced = true
            }
            val latestOnZoomChanged by rememberUpdatedState(onZoomChanged)
            LaunchedEffect(zoom, state.drawable) {
                snapshotFlow { Triple(zoom.scale.value, zoom.offsetX.value, zoom.offsetY.value) }
                    .collect { (scale, offsetX, offsetY) ->
                        val report = latestOnZoomChanged ?: return@collect
                        val fitted = fittedPhotoSize(
                            containerSize.width.toFloat(),
                            containerSize.height.toFloat(),
                            state.drawable.intrinsicWidth.toFloat(),
                            state.drawable.intrinsicHeight.toFloat(),
                        )
                        report(
                            if (scale <= 1f || fitted.first <= 0f || fitted.second <= 0f) SharedZoom()
                            else SharedZoom(scale, offsetX / fitted.first, offsetY / fitted.second),
                        )
                    }
            }
            LaunchedEffect(zoomTapGeneration) {
                if (zoomTapGeneration == 0) return@LaunchedEffect
                val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                val firstZoom = minOf(DOUBLE_TAP_ZOOM, settings.photoMaxZoom)
                val target = if (settings.oneToOneZoom) {
                    val shown = fittedPhotoSize(
                        containerSize.width.toFloat(), containerSize.height.toFloat(),
                        state.drawable.intrinsicWidth.toFloat(), state.drawable.intrinsicHeight.toFloat(),
                    )
                    val realSize = realSizeScale(
                        photoSize.width, photoSize.height, maxOf(shown.first, shown.second) * rotationFit.value, settings.photoMaxZoom,
                    )
                    doubleTapTargetWithRealSize(zoom.currentScale, if (latestFillScale > 1f) latestFillScale else firstZoom, realSize)
                } else {
                    WidePanoramaPolicy.doubleTapTarget(zoom.currentScale, latestFillScale, firstZoom)
                }
                if (target == 1f) {
                    // Keep pager locked until the settle-back finishes; an interruption freezes
                    // the scale above identity and the flag must stay consistent with it.
                    zoom.zoomTo(center, 1f, null, settings.photoMaxZoom)
                    onZoomedChange(false)
                } else {
                    onZoomedChange(WidePanoramaPolicy.locksPager(target, latestFillScale))
                    zoom.zoomTo(center, target, zoomTapPosition, settings.photoMaxZoom)
                }
            }
            fingerZoom?.Follow(zoom, settings.photoMaxZoom, { WidePanoramaPolicy.locksPager(it, latestFillScale) }, onZoomedChange)
            val selection = remember(state.drawable, textRecognizer) {
                textRecognizer?.let { TextSelectionController(state.drawable, it) }
            }
            val selectionActive = selection?.active == true
            LaunchedEffect(selectionActive) { onTextSelectionActiveChange(selectionActive) }
            DisposableEffect(selection) { onDispose { onTextSelectionActiveChange(false) } }
            val imageRect = fitCenterRect(
                state.drawable.intrinsicWidth.toFloat(),
                state.drawable.intrinsicHeight.toFloat(),
                containerSize,
            )
            val latestImageRect by rememberUpdatedState(imageRect)
            val layerScale = { zoom.scale.value * rotationFit.value }
            val onTextLongPress = rememberTextSelectionLongPress(selection, scope) { latestImageRect }
            Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    // Transform gestures sit outside the layer so pan, centroid and velocity are
                    // in screen pixels; inside it they would be divided by the zoom, leaving the
                    // finger sliding over the photo and flings 1/scale as strong.
                    .pointerInput(state.drawable, settings.pinchZoom, settings.photoMaxZoom, settings.rotatePhotos) {
                        detectViewerTransformGestures(
                            isZoomed = { zoom.isZoomed },
                            yieldsSinglePointerPan = { pan ->
                                val bounds = zoom.panLimits(zoom.currentScale)
                                WidePanoramaPolicy.yieldsToParent(
                                    pan.x, pan.y, zoom.offsetX.value, bounds.x, bounds.y, zoom.currentScale, latestFillScale,
                                )
                            },
                            allowPinch = settings.pinchZoom,
                            onRotate = if (settings.rotatePhotos) {
                                { degrees -> scope.launch { rotation.snapTo(snappedRotation + degrees) } }
                            } else null,
                            onRotateEnd = {
                                val target = snapRotationDegrees(rotation.value)
                                snappedRotation = target
                                val fitTarget = quarterTurnFitScale(
                                    state.drawable.intrinsicWidth.toFloat(),
                                    state.drawable.intrinsicHeight.toFloat(),
                                    containerSize.width.toFloat(),
                                    containerSize.height.toFloat(),
                                    target,
                                )
                                scope.launch { rotation.animateTo(target) }
                                scope.launch { rotationFit.animateTo(fitTarget) }
                                // Back to fit-to-screen so pan limits follow the new orientation.
                                scope.launch {
                                    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                    zoom.zoomTo(center, 1f, null, settings.photoMaxZoom)
                                    onZoomedChange(false)
                                }
                            },
                            onGestureStart = { scope.launch { zoom.stopTransitions() } },
                            onGesture = { centroid, pan, factor ->
                                val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                scope.launch {
                                    zoom.applyGesture(center, centroid, pan, factor, 1f, settings.photoMaxZoom)
                                    onZoomedChange(WidePanoramaPolicy.locksPager(zoom.currentScale, latestFillScale))
                                }
                            },
                            onGestureEnd = { velocity ->
                                if (!zoom.isZoomed && zoom.currentScale > 1f) {
                                    // Pinch/drag ended just above identity: settle smoothly
                                    // to 1x instead of freezing at a sub-threshold zoom.
                                    scope.launch {
                                        val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                        zoom.zoomTo(center, 1f, null, settings.photoMaxZoom)
                                        onZoomedChange(false)
                                    }
                                } else {
                                    zoom.fling(velocity, scope)
                                }
                            },
                        )
                    }
                    .graphicsLayer {
                        // Until the zoom state is placed, a frame after the first layout, draw it placed already.
                        if (!panoramaPlaced && panoramaOpeningZoom != null && placeWidePanorama(
                                state.drawable.intrinsicWidth, state.drawable.intrinsicHeight, panoramaOpeningZoom,
                            )
                        ) return@graphicsLayer
                        scaleX = zoom.scale.value * rotationFit.value
                        scaleY = zoom.scale.value * rotationFit.value
                        translationX = zoom.offsetX.value
                        translationY = zoom.offsetY.value
                        rotationZ = rotation.value
                    }
                    .then(
                        if (selection == null) Modifier else Modifier.pointerInput(selection) {
                            detectTextSelectionGestures(
                                controller = selection,
                                imageRect = { latestImageRect },
                                layerScale = layerScale,
                                onLongPress = onTextLongPress,
                            )
                        },
                    ),
            ) {
                AndroidView(
                    factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                    update = {
                        it.setImageDrawable(state.drawable)
                        // AndroidView's native accessibility child must expose the same localized label.
                        it.contentDescription = description
                    },
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = description },
                )
                if (selection != null) {
                    TextSelectionHighlights(selection, imageRect, layerScale())
                }
                if (qrOutline != null) QrOutline(qrOutline, imageRect, layerScale())
            }
            if (selection != null) {
                if (selection.recognizing) {
                    TextRecognitionProgress(Modifier.align(Alignment.Center))
                }
                TextSelectionToolbar(
                    controller = selection,
                    imageRect = imageRect,
                    transform = PhotoLayerTransform(
                        containerSize = containerSize,
                        scale = layerScale(),
                        rotationDegrees = rotation.value,
                        translation = Offset(zoom.offsetX.value, zoom.offsetY.value),
                    ),
                )
            }
            }
            DisposableEffect(state.drawable) {
                state.drawable.setViewerAnimationRunning(true)
                onDispose { state.drawable.setViewerAnimationRunning(false) }
            }
        }
        is PhotoLoadState.Error -> ViewerUnsupportedMedia()
        // The page forces its own size on its content: without the box the indicator filled the screen.
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { GalleryLoadingIndicator(Modifier.size(40.dp)) }
    }
}

internal suspend fun PointerInputScope.detectViewerTransformGestures(
    isZoomed: () -> Boolean,
    /** True when a one-finger drag that crossed the touch slop is left to the parents (pager, vertical gestures). */
    yieldsSinglePointerPan: (Offset) -> Boolean = { false },
    allowPinch: Boolean = true,
    onRotate: ((degrees: Float) -> Unit)? = null,
    onRotateEnd: () -> Unit = {},
    onGestureStart: () -> Unit = {},
    onGesture: (centroid: Offset, pan: Offset, zoom: Float) -> Unit,
    onGestureEnd: (velocity: Offset) -> Unit = {},
) {
    awaitEachGesture {
        var rotationTotal = 0f
        var rotating = false
        var transforming = false
        var started = false
        var yielded = false
        var pendingSinglePointerPan = Offset.Zero
        var trackedPointerId: PointerId? = null
        val velocityTracker = VelocityTracker()
        do {
            val event = awaitPointerEvent()
            // Feed the tracker from ONE stable pointer so pinch velocity stays sane; when that pointer
            // lifts we stop feeding rather than jump to another finger's position, which would fabricate
            // a velocity spike. It is fed from the first touch and with the samples batched in each
            // event: a quick flick is over in a few frames and needs all of them for its speed.
            if (trackedPointerId == null) trackedPointerId = event.changes.firstOrNull { it.pressed }?.id
            event.changes.firstOrNull { it.id == trackedPointerId }?.let(velocityTracker::addPointerInputChange)
            val pressedPointers = event.changes.count { it.pressed }
            val rawZoom = event.calculateZoom()
            val pan = event.calculatePan()
            var gesturePan = pan
            if (!transforming) {
                when {
                    (allowPinch || onRotate != null) && pressedPointers >= 2 -> transforming = true
                    isZoomed() && pressedPointers == 1 && !yielded -> {
                        pendingSinglePointerPan += pan
                        if (pendingSinglePointerPan.getDistance() > viewConfiguration.touchSlop) {
                            if (yieldsSinglePointerPan(pendingSinglePointerPan)) {
                                yielded = true
                            } else {
                                transforming = true
                                gesturePan = pendingSinglePointerPan
                            }
                        }
                    }
                }
            }
            if (transforming) {
                if (!started) {
                    started = true
                    onGestureStart()
                }
                if (rawZoom != 1f || gesturePan != Offset.Zero) {
                    // Honor the pinch-zoom setting even while already zoomed: without it a
                    // two-finger gesture contributes pan only, never scale.
                    onGesture(event.calculateCentroid(), gesturePan, if (allowPinch) rawZoom else 1f)
                }
                if (onRotate != null && pressedPointers >= 2) {
                    rotationTotal += event.calculateRotation()
                    // A slop keeps an ordinary pinch from tilting the photo.
                    if (!rotating && abs(rotationTotal) > ROTATE_SLOP_DEGREES) rotating = true
                    if (rotating) onRotate(rotationTotal)
                }
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (started) {
            val velocity = velocityTracker.calculateVelocity()
            onGestureEnd(Offset(velocity.x, velocity.y))
        }
        if (rotating) onRotateEnd()
    }
}

/** Width and height of an image fitted (FIT_CENTER) inside a container, or 0 x 0 while unmeasured. */
private fun fittedPhotoSize(containerWidth: Float, containerHeight: Float, imageWidth: Float, imageHeight: Float): Pair<Float, Float> {
    if (containerWidth <= 0f || containerHeight <= 0f || imageWidth <= 0f || imageHeight <= 0f) return 0f to 0f
    val fit = min(containerWidth / imageWidth, containerHeight / imageHeight)
    return imageWidth * fit to imageHeight * fit
}

/** The "Showing on outer screen" chip of the top bar; tapping it stops the sharing. */
@Composable
private fun SharingIndicator(onStop: () -> Unit, modifier: Modifier = Modifier) {
    val stopLabel = stringResource(R.string.viewer_shared_stop)
    androidx.compose.material3.Surface(
        onClick = onStop,
        modifier = modifier.widthIn(max = 280.dp).padding(horizontal = 4.dp),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 8.dp).heightIn(min = 40.dp).semantics { contentDescription = stopLabel },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(GalleryMenuIcons.ShowOnOuterDisplay, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.viewer_showing_on_outer_screen),
                Modifier.weight(1f, fill = false).padding(horizontal = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(GalleryIcons.Close, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

internal fun isQuarterTurn(degrees: Float): Boolean = (degrees / 90f).roundToInt() % 2 != 0

/**
 * Extra scale that refits a FIT_CENTER photo after a view rotation of [degrees]: on a quarter turn
 * the rotated sides must fit the container swapped; half and full turns keep the original fit.
 */
internal fun quarterTurnFitScale(
    imageWidth: Float,
    imageHeight: Float,
    containerWidth: Float,
    containerHeight: Float,
    degrees: Float,
): Float {
    if (!isQuarterTurn(degrees) || imageWidth <= 0f || imageHeight <= 0f ||
        containerWidth <= 0f || containerHeight <= 0f
    ) return 1f
    val fit = min(containerWidth / imageWidth, containerHeight / imageHeight)
    val rotatedFit = min(containerWidth / imageHeight, containerHeight / imageWidth)
    return rotatedFit / fit
}

/** Snaps a free rotation to the nearest quarter turn. */
internal fun snapRotationDegrees(degrees: Float): Float = (degrees / 90f).roundToInt() * 90f

private const val ROTATE_SLOP_DEGREES = 15f

/** Double-tap zoom level, matching Google Photos (measured 2.5x in both orientations). */
private const val DOUBLE_TAP_ZOOM = 2.5f

@Composable
private fun VideoSurface(
    controller: VideoViewerController?,
    state: VideoViewerState?,
    aspectRatio: Float?,
    settings: GestureSettings,
    zoomTapPosition: Offset,
    zoomTapGeneration: Int,
    onZoomedChange: (Boolean) -> Unit,
    fingerZoom: ViewerFingerZoom? = null,
    poster: @Composable () -> Unit = {},
) {
    // The player is created only once the open transition settles; until then (and until its
    // first decoded frame) the thumbnail stands in, so opening a video morphs instead of flashing
    // black. A spinner appears only when loading is genuinely slow.
    var slowLoading by remember(controller) { mutableStateOf(false) }
    LaunchedEffect(controller, state is VideoViewerState.Ready) {
        slowLoading = false
        if (state !is VideoViewerState.Ready) {
            delay(600)
            slowLoading = true
        }
    }
    if (controller == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            poster()
            if (slowLoading) GalleryLoadingIndicator()
        }
        return
    }
    val waiting by controller.waiting.collectAsState()
    val description = stringResource(R.string.viewer_video_description)
    val scope = rememberCoroutineScope()
    var videoContainerSize by remember(controller) { mutableStateOf(IntSize.Zero) }
    // The video sits in the middle of this; a double tap comes in its measures, a pinch in those of the video.
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val resolvedAspectRatio = (state as? VideoViewerState.Ready)?.aspectRatio ?: aspectRatio
    val zoom = remember(controller) {
        ZoomPanState(
            density = density,
            maxOffsets = { candidateScale ->
                val halfSpan = (candidateScale - 1f) / 2f
                Offset(videoContainerSize.width * halfSpan, videoContainerSize.height * halfSpan)
            },
        )
    }
    fingerZoom?.Follow(zoom, settings.videoMaxZoom, { it > ZoomPanState.ZOOMED_THRESHOLD }, onZoomedChange)
    LaunchedEffect(zoomTapGeneration) {
        if (zoomTapGeneration == 0) return@LaunchedEffect
        val center = Offset(pageSize.width / 2f, pageSize.height / 2f)
        if (zoom.currentScale > ZoomPanState.ZOOMED_THRESHOLD) {
            // Keep pager locked until the settle-back finishes; an interruption freezes
            // the scale above identity and the flag must stay consistent with it.
            zoom.zoomTo(center, 1f, null, settings.videoMaxZoom)
            onZoomedChange(false)
        } else {
            onZoomedChange(true)
            zoom.zoomTo(center, minOf(DOUBLE_TAP_ZOOM, settings.videoMaxZoom), zoomTapPosition, settings.videoMaxZoom)
        }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { pageSize = it }, contentAlignment = Alignment.Center) {
        // The factory attaches the surface only once, so a controller swapped in without passing
        // through null (the external viewer opening another file) needs a fresh SurfaceView.
        if (state !is VideoViewerState.Failure) key(controller) {
            AndroidView(
                factory = { context -> android.view.SurfaceView(context).also(controller::attachSurface) },
                modifier = (resolvedAspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier.fillMaxSize())
                    .onSizeChanged { videoContainerSize = it }
                    // Outside the layer: gestures must see screen pixels, not zoomed ones.
                    .pointerInput(controller, settings.pinchZoom, settings.videoMaxZoom) {
                        detectViewerTransformGestures(
                            isZoomed = { zoom.isZoomed },
                            allowPinch = settings.pinchZoom,
                            onGestureStart = { scope.launch { zoom.stopTransitions() } },
                            onGesture = { centroid, pan, factor ->
                                val center = Offset(videoContainerSize.width / 2f, videoContainerSize.height / 2f)
                                scope.launch {
                                    zoom.applyGesture(center, centroid, pan, factor, 1f, settings.videoMaxZoom)
                                    onZoomedChange(zoom.isZoomed)
                                }
                            },
                            onGestureEnd = { velocity ->
                                if (!zoom.isZoomed && zoom.currentScale > 1f) {
                                    // Pinch/drag ended just above identity: settle smoothly
                                    // to 1x instead of freezing at a sub-threshold zoom.
                                    scope.launch {
                                        val center = Offset(videoContainerSize.width / 2f, videoContainerSize.height / 2f)
                                        zoom.zoomTo(center, 1f, null, settings.videoMaxZoom)
                                        onZoomedChange(false)
                                    }
                                } else {
                                    zoom.fling(velocity, scope)
                                }
                            },
                        )
                    }
                    .graphicsLayer(
                        scaleX = zoom.scale.value,
                        scaleY = zoom.scale.value,
                        translationX = zoom.offsetX.value,
                        translationY = zoom.offsetY.value,
                    )
                    .semantics { contentDescription = description },
            )
        }
        AnimatedVisibility(
            visible = state !is VideoViewerState.Failure &&
                (state as? VideoViewerState.Ready)?.firstFrameRendered != true,
            enter = EnterTransition.None,
            exit = fadeOut(tween(220)),
        ) { poster() }
        if (state is VideoViewerState.Ready) {
            val cues by controller.cues.collectAsState()
            // Sized like the picture, so the lines sit on the video rather than under the player bar.
            Box(resolvedAspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier.fillMaxSize()) {
                VideoSubtitleOverlay(cues, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
            }
        }
        when (state) {
            is VideoViewerState.Ready -> Unit
            is VideoViewerState.Failure -> LocalRepairActions.current?.failure?.invoke()
                ?: if (state.connectionLost) ViewerServerGone(controller::retry) else ViewerUnsupportedMedia()
            VideoViewerState.Idle,
            is VideoViewerState.Loading,
            // While it waits to play, the viewer shows it over everything.
            null -> if (slowLoading && !waiting) GalleryLoadingIndicator()
            VideoViewerState.Released -> Unit
        }
        if ((state as? VideoViewerState.Ready)?.usedSoftwareDecoder == true) {
            Text(
                text = stringResource(R.string.viewer_software_decoder_warning),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(16.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
    DisposableEffect(controller) { onDispose { controller.attachSurface(null) } }
}

@Composable
private fun VideoPlaybackControl(
    controller: VideoViewerController,
    state: VideoViewerState?,
    visible: Boolean,
    waiting: Boolean,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = state as? VideoViewerState.Ready ?: return
    val playing = current.isPlaying || waiting
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(CHROME_FADE_MILLIS)),
        exit = fadeOut(tween(CHROME_FADE_MILLIS)),
        modifier = modifier,
    ) {
        // One large play/pause target in the middle; mute sits next to the scrubber.
        val label = stringResource(if (playing) R.string.viewer_pause else R.string.viewer_play)
        ViewerTooltip(label, ViewerShortcutKeys.PlayPause) {
            FilledIconButton(
                onClick = {
                    onInteraction()
                    if (playing) controller.pause() else controller.play()
                },
                shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                modifier = Modifier.size(72.dp),
                colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(
                    containerColor = GalleryOverlayTokens.ControlSurface,
                    contentColor = GalleryOverlayTokens.Content,
                ),
            ) {
                Icon(
                    imageVector = if (playing) GalleryIcons.Pause else GalleryIcons.Play,
                    contentDescription = label,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
    }
}

/** Mute toggle for the scrubber row. */
@Composable
private fun VideoMuteButton(
    controller: VideoViewerController,
    state: VideoViewerState?,
    onInteraction: () -> Unit,
    onMuteToggle: (Boolean) -> Unit,
) {
    val current = state as? VideoViewerState.Ready ?: return
    GalleryExpressiveIconButton(
        onClick = {
            onInteraction()
            if (current.isMuted) {
                controller.unmute()
                onMuteToggle(false)
            } else {
                controller.mute()
                onMuteToggle(true)
            }
        },
    ) {
        Icon(
            imageVector = if (current.isMuted) GalleryIcons.VolumeOff else GalleryIcons.Volume,
            contentDescription = stringResource(if (current.isMuted) R.string.viewer_unmute else R.string.viewer_mute),
            tint = GalleryOverlayTokens.Content,
        )
    }
}

@Composable
private fun ViewerChromeScrim(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(CHROME_FADE_MILLIS)),
        exit = fadeOut(tween(CHROME_FADE_MILLIS)),
        modifier = modifier.fillMaxSize().testTag(VIEWER_CHROME_SCRIM_TEST_TAG),
    ) {
        Box(Modifier.fillMaxSize().background(GalleryOverlayTokens.ScrimBase)) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to GalleryOverlayTokens.ScrimTop,
                            0.20f to GalleryOverlayTokens.ScrimMiddle,
                            0.80f to GalleryOverlayTokens.ScrimMiddle,
                            1f to GalleryOverlayTokens.ScrimBottom,
                        ),
                    ),
                ),
            )
        }
    }
}


/** Hold-to-slow-motion layers: buffering veil, the 0.25× preview, the save offer and failures. */
@Composable
internal fun BoxScope.SlowMotionOverlay(
    state: HoldSlowMotionState,
    saveProgress: Float?,
    onSave: (SlowMotionClip) -> Unit,
    onDismiss: () -> Unit,
    onCancelSave: () -> Unit,
) {
    when (val slow = state) {
        HoldSlowMotionState.Buffering -> Box(
            Modifier.fillMaxSize().background(GalleryOverlayTokens.SoftVeil),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GalleryLoadingIndicator(color = GalleryOverlayTokens.Content)
                Text(stringResource(R.string.viewer_slow_motion_buffering), color = GalleryOverlayTokens.Content)
            }
        }
        is HoldSlowMotionState.Playing -> {
            Image(
                bitmap = slow.frame.asImageBitmap(),
                contentDescription = stringResource(R.string.viewer_slow_motion_preview),
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentScale = ContentScale.Fit,
            )
            Row(
                modifier = Modifier.align(Alignment.TopCenter)
                    .slowMotionOverlayTopPadding()
                    .background(GalleryOverlayTokens.TimelineSurface, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    GalleryIcons.SlowMotion,
                    contentDescription = null,
                    tint = GalleryOverlayTokens.Content,
                    modifier = Modifier.size(20.dp),
                )
                Text(slowMotionRateLabel(slow.rate), color = GalleryOverlayTokens.Content, style = MaterialTheme.typography.titleMedium)
            }
        }
        is HoldSlowMotionState.ReadyToSave -> Row(
            modifier = Modifier.align(Alignment.TopCenter).slowMotionOverlayTopPadding(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val saving = saveProgress != null
            GalleryExpressiveButton(
                onClick = { onSave(slow.clip) },
                enabled = !saving,
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                if (saving) {
                    GalleryLoadingIndicator(
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                        color = LocalContentColor.current,
                    )
                } else {
                    Icon(
                        GalleryIcons.SlowMotion,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                }
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.viewer_save_slow_motion_clip))
            }
            if (saving) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = onCancelSave,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.viewer_cancel))
                }
            } else {
                val dismissLabel = stringResource(R.string.viewer_dismiss_slow_motion_clip)
                androidx.compose.material3.FilledTonalIconButton(
                    onClick = onDismiss,
                    shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                ) {
                    Icon(GalleryIcons.Close, contentDescription = dismissLabel)
                }
            }
        }
        is HoldSlowMotionState.Failure -> Text(
            slow.message,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.align(Alignment.TopCenter)
                .slowMotionOverlayTopPadding()
                .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp))
                .padding(12.dp),
        )
        HoldSlowMotionState.Idle -> Unit
    }
}

/** Places slow-motion overlays just under the top bar so they never cover Back, Details or More. */
@Composable
internal fun Modifier.slowMotionOverlayTopPadding() =
    windowInsetsPadding(viewerTopInsets()).padding(top = 76.dp, start = 16.dp, end = 16.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun viewerTopInsets() = WindowInsets.statusBarsIgnoringVisibility
    .union(WindowInsets.displayCutout)
    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun viewerBottomInsets() = WindowInsets.navigationBarsIgnoringVisibility
    .union(WindowInsets.displayCutout)
    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

internal tailrec fun Context.findViewerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findViewerActivity()
    else -> null
}

internal fun formatVideoTime(positionMillis: Long): String {
    val totalSeconds = (positionMillis.coerceAtLeast(0L) / 1_000L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
    }
}

private const val VIDEO_CHROME_TIMEOUT_MILLIS = 3_000L
private const val VIDEO_POSITION_UPDATE_MILLIS = 200L
private const val PLAY_PAUSE_PULSE_MILLIS = 700L
private const val CHROME_FADE_MILLIS = 150
/** Auto-hide fade; the chrome keeps its position and stays tappable until it ends. */
private const val VIDEO_CHROME_AUTO_HIDE_FADE_MILLIS = 700
private const val SLOW_MOTION_OFFER_TIMEOUT_MILLIS = 8_000L
internal const val VIEWER_CHROME_SCRIM_TEST_TAG = "viewer_chrome_scrim"
internal const val VIDEO_LEGACY_SEEK_BAR_TEST_TAG = "video_legacy_seek_bar"
internal const val VIDEO_FRAME_SCRUBBER_TEST_TAG = "video_frame_scrubber"

/** Accessibility label for a filmstrip thumbnail: media kind and capture time, no window total. */
internal fun viewerThumbnailDescription(resources: android.content.res.Resources, item: ViewerMedia): String {
    val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        .format(java.util.Date(item.timelineSortMillis))
    return resources.getString(
        if (item.kind == MediaKind.Video) R.string.viewer_thumbnail_video else R.string.viewer_thumbnail_photo,
        date,
    )
}

/** The item that the pages have at [page], which is still the one of the list before until they are laid out again. */
private fun PagerState.shownKey(page: Int): Any? = layoutInfo.visiblePagesInfo.firstOrNull { it.index == page }?.key
