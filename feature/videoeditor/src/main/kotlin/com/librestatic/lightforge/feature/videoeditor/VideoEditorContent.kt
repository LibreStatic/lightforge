package com.librestatic.lightforge.feature.videoeditor

import com.librestatic.lightforge.core.annotation.AnnotationShape
import com.librestatic.lightforge.core.annotation.AnnotationAppearance
import com.librestatic.lightforge.core.annotation.AnnotationPoint
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.core.designsystem.GalleryFoldInfo
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveChoiceGroup
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryMonoTypography
import com.librestatic.lightforge.core.designsystem.LocalMediaEditorLayout
import com.librestatic.lightforge.core.designsystem.MEDIA_EDITOR_MAX_ZOOM
import com.librestatic.lightforge.core.designsystem.MediaEditorArrangement
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutButtons
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutPrefs
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutStore
import com.librestatic.lightforge.core.designsystem.rememberMediaEditorLayoutChoices
import com.librestatic.lightforge.core.designsystem.MediaEditorHistory
import com.librestatic.lightforge.core.designsystem.mediaEditorCoverScale
import com.librestatic.lightforge.core.designsystem.MediaEditorZoomResetChip
import com.librestatic.lightforge.core.designsystem.mediaEditorZoomGestures
import com.librestatic.lightforge.core.designsystem.mediaEditorZoomLayer
import com.librestatic.lightforge.core.designsystem.rememberMediaEditorZoomState
import com.librestatic.lightforge.core.designsystem.EditorAdjustmentSlider
import com.librestatic.lightforge.core.designsystem.EditorAdjustmentSliderRules
import com.librestatic.lightforge.core.designsystem.EditorColorSwatch
import com.librestatic.lightforge.core.designsystem.EditorSliderHeader
import com.librestatic.lightforge.core.designsystem.EditorSliderIcon
import androidx.compose.ui.graphics.vector.ImageVector
import com.librestatic.lightforge.core.designsystem.MediaEditorScaffold
import com.librestatic.lightforge.core.designsystem.MediaEditorShortcut
import com.librestatic.lightforge.core.designsystem.mediaEditorShortcuts
import com.librestatic.lightforge.core.designsystem.MediaEditorToolChip
import com.librestatic.lightforge.core.designsystem.MediaEditorToolChips
import com.librestatic.lightforge.core.designsystem.MediaEditorTopBar
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import com.librestatic.lightforge.core.editing.video.BuiltInLook
import com.librestatic.lightforge.core.editing.video.CubeLut
import com.librestatic.lightforge.core.editing.video.CustomLutOption
import com.librestatic.lightforge.core.editing.video.HueBand
import com.librestatic.lightforge.core.editing.video.LogInputProfile
import com.librestatic.lightforge.core.editing.video.LogWheel
import com.librestatic.lightforge.core.editing.video.LutReference
import com.librestatic.lightforge.core.editing.video.RealtimeColorLut
import com.librestatic.lightforge.core.editing.video.VideoAspectMode
import com.librestatic.lightforge.core.editing.video.VideoAspectOverride
import com.librestatic.lightforge.core.editing.video.VideoColorGrade
import com.librestatic.lightforge.core.editing.video.VideoColorGradeEffects
import com.librestatic.lightforge.core.editing.video.VideoEncoderCapabilities
import com.librestatic.lightforge.core.editing.video.VideoOutputCodec
import com.librestatic.lightforge.core.editing.video.VideoOutputQuality
import com.librestatic.lightforge.core.editing.video.VideoSourceInfo
import com.librestatic.lightforge.core.editing.video.VideoStraighten
import com.librestatic.lightforge.core.editing.video.VideoOutputSettings
import com.librestatic.lightforge.core.editing.video.VideoDynamicRange
import com.librestatic.lightforge.core.editing.video.VideoGeometry
import com.librestatic.lightforge.core.editing.video.SlowMotionAudioMode
import com.librestatic.lightforge.core.editing.video.SlowMotionSegment
import com.librestatic.lightforge.core.editing.video.VideoAnnotationEffect
import com.librestatic.lightforge.core.editing.video.VideoAnnotationLayer
import com.librestatic.lightforge.core.editing.video.VideoExportPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PreviewCubeSize = 17
internal const val FilmstripFrameCount = 8

/** Arrow keys step about one frame at 30 fps; Shift+arrows and J jump a second. */
private const val ShortcutFrameMillis = 33L
private const val ShortcutJumpMillis = 1_000L
private const val GeometryPreviewDebounceMillis = 50L
internal val EditorChipModifier = Modifier.widthIn(min = 80.dp).heightIn(min = 48.dp)

/**
 * Selected editor chips use the emphasis pair (primary / onPrimary) instead of Material's
 * secondaryContainer: some dynamic palettes (Motorola on Android 16) resolve that to a mid grey
 * with black text, which reads as disabled next to the dark editor panels.
 */
@Composable
internal fun editorFilterChipColors(): SelectableChipColors {
    val scheme = MaterialTheme.colorScheme
    return FilterChipDefaults.filterChipColors(
        selectedContainerColor = scheme.primary,
        selectedLabelColor = scheme.onPrimary,
        selectedLeadingIconColor = scheme.onPrimary,
        selectedTrailingIconColor = scheme.onPrimary,
    )
}

/** Segmented buttons in the editor, with the same selected pair as [editorFilterChipColors]. */
@Composable
internal fun editorSegmentedButtonColors(): SegmentedButtonColors {
    val scheme = MaterialTheme.colorScheme
    return SegmentedButtonDefaults.colors(
        activeContainerColor = scheme.primary,
        activeContentColor = scheme.onPrimary,
    )
}

private data class VideoGradePreviewRequest(
    val grade: VideoColorGrade,
    val customLut: CubeLut?,
)

data class VideoEditorContentState(
    val currentMillis: Long = 0,
    val durationMillis: Long = 0,
    val trimStartMillis: Long = 0,
    val trimEndMillis: Long = 0,
    val speed: Float = 1f,
    val interpolateSlowMotion: Boolean = true,
    val originalAudioVolume: Float = 1f,
    val selectedMusicName: String? = null,
    val selectedMusicUri: Uri? = null,
    val musicVolume: Float = 0.6f,
    val isExporting: Boolean = false,
    val isDirty: Boolean = false,
    val statusMessage: String? = null,
    val colorGrade: VideoColorGrade = VideoColorGrade(),
    val customLuts: List<CustomLutOption> = emptyList(),
    val activeCustomLut: CubeLut? = null,
    val outputQuality: VideoOutputQuality = VideoOutputQuality.H264Compatible,
    val dynamicRange: VideoDynamicRange = VideoDynamicRange.SdrRec709,
    val geometry: VideoGeometry = VideoGeometry(),
    val logDetectionMessage: String? = null,
    val isHevcMain10Available: Boolean = false,
    val isHlgExportAvailable: Boolean = false,
    val isHdr10ExportAvailable: Boolean = false,
    val slowMotionSegments: List<SlowMotionSegment> = emptyList(),
    val selectedSlowMotionSegmentId: String? = null,
    val slowMotionMarkInMillis: Long? = null,
    val exportProgress: Float? = null,
    val exportPhase: VideoExportPhase? = null,
    val usedSoftwareCodec: Boolean = false,
    val annotations: List<VideoAnnotationLayer> = emptyList(),
    val selectedAnnotationId: String? = null,
    val annotationTrackingProgress: Float? = null,
    val annotationTrackingCorrectionMillis: Long? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** Converter-style export options (`VideoEditRecipe.output`). */
    val output: VideoOutputSettings = VideoOutputSettings(),
    /** The probed source for the output plan and summary; null until read (or unreadable). */
    val outputSource: VideoSourceInfo? = null,
    /** This device's video encoders; null until known (the plan then assumes every codec works). */
    val outputEncoders: VideoEncoderCapabilities? = null,
    /** Codecs this device can encode; null when unknown (every codec is offered). */
    val supportedOutputCodecs: Set<VideoOutputCodec>? = null,
)

private data class VideoAnnotationActions(
    val add: (VideoAnnotationLayer) -> Unit,
    val update: (VideoAnnotationLayer) -> Unit,
    val erase: (List<AnnotationPoint>, Long) -> Unit,
    val select: (String?) -> Unit,
    val delete: (String) -> Unit,
    val move: (String, Int) -> Unit,
    val clear: () -> Unit,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val addKeyframe: (String, Long) -> Unit,
    val track: (String, Long) -> Unit,
    val cancelTracking: () -> Unit,
)

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun VideoEditorContent(
    sessionId: String,
    state: VideoEditorContentState,
    controller: VideoViewerController?,
    onBack: () -> Unit,
    onSaveCopy: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onInterpolateSlowMotionChange: (Boolean) -> Unit = {},
    onOriginalVolumeChange: (Float) -> Unit,
    onChooseMusic: () -> Unit,
    onRemoveMusic: () -> Unit,
    onMusicVolumeChange: (Float) -> Unit = {},
    onSeek: (Long) -> Unit,
    onTrimChange: (Long, Long) -> Unit,
    onColorGradeChange: (VideoColorGrade) -> Unit = {},
    onOutputQualityChange: (VideoOutputQuality) -> Unit = {},
    onDynamicRangeChange: (VideoDynamicRange) -> Unit = {},
    onGeometryChange: (VideoGeometry) -> Unit = {},
    onImportLut: () -> Unit = {},
    onMarkSlowMotionIn: (Long) -> Unit = {},
    onMarkSlowMotionOut: (Long) -> Unit = {},
    onSelectSlowMotionSegment: (String) -> Unit = {},
    onUpdateSlowMotionSegment: (SlowMotionSegment) -> Unit = {},
    onDeleteSlowMotionSegment: (String) -> Unit = {},
    onAddAnnotation: (VideoAnnotationLayer) -> Unit = {},
    onUpdateAnnotation: (VideoAnnotationLayer) -> Unit = {},
    onEraseAnnotations: (List<AnnotationPoint>, Long) -> Unit = { _, _ -> },
    onSelectAnnotation: (String?) -> Unit = {},
    onDeleteAnnotation: (String) -> Unit = {},
    onMoveAnnotation: (String, Int) -> Unit = { _, _ -> },
    onClearAnnotations: () -> Unit = {},
    onUndoAnnotation: () -> Unit = {},
    onRedoAnnotation: () -> Unit = {},
    onAddAnnotationKeyframe: (String, Long) -> Unit = { _, _ -> },
    onTrackAnnotation: (String, Long) -> Unit = { _, _ -> },
    onCancelAnnotationTracking: () -> Unit = {},
    onCancelExport: () -> Unit = {},
    onContinueInBackground: (() -> Unit)? = null,
    onPositionCheckpoint: (Long) -> Unit = {},
    onOutputSettingsChange: (VideoOutputSettings) -> Unit = {},
    /** Saves the paused frame as a still; the position is in source time (the controller plays the source). */
    onSaveFrame: (positionMs: Long) -> Unit = {},
    foldInfo: GalleryFoldInfo? = null,
    /** Where the preview layout choices are remembered; null keeps them in the editor's own preferences. */
    layoutStore: MediaEditorLayoutStore? = null,
    modifier: Modifier = Modifier,
) {
    require(sessionId.isNotBlank())
    key(sessionId) {
    var previewPositionMillis by rememberSaveable(sessionId) { mutableLongStateOf(state.currentMillis) }
    var selectedTab by rememberSaveable(sessionId) { mutableIntStateOf(0) }
    var showExportSheet by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable(sessionId) { mutableStateOf(false) }
    // Held on the preview to see the original: it bypasses the grade without touching the recipe.
    var comparingOriginal by remember(sessionId) { mutableStateOf(false) }
    // Crop editing shows the whole, unrotated frame so the rectangle maps 1:1 onto the source.
    var cropEditing by rememberSaveable(sessionId) { mutableStateOf(false) }
    val cropActive = cropEditing && VideoEditorTool.fromIndex(selectedTab) == VideoEditorTool.Transform
    val previewGeometry = if (cropActive) VideoGeometry() else state.geometry
    var annotationTool by rememberSaveable(sessionId, stateSaver = VideoAnnotationToolStateSaver) {
        mutableStateOf(VideoAnnotationToolState())
    }
    val annotationActions = VideoAnnotationActions(
        onAddAnnotation,
        onUpdateAnnotation,
        onEraseAnnotations,
        onSelectAnnotation,
        onDeleteAnnotation,
        onMoveAnnotation,
        onClearAnnotations,
        onUndoAnnotation,
        onRedoAnnotation,
        onAddAnnotationKeyframe,
        onTrackAnnotation,
        onCancelAnnotationTracking,
    )
    val context = LocalContext.current
    val layoutPrefs = layoutStore ?: remember(context) { MediaEditorLayoutPrefs(context, "video_editor_layout") }
    // The editor opens on the arrangement that suits the video, then on whatever was last picked for
    // videos of that shape. Choices are only written when the person makes them.
    val sourceAspect = state.sourceDisplayAspect()
    val layoutChoices = rememberMediaEditorLayoutChoices(layoutPrefs, sourceAspect)
    val arrangement = layoutChoices.arrangement
    val fillPreview = layoutChoices.fill
    val mediaFraction = layoutChoices.mediaFraction
    val musicController = remember(sessionId, state.selectedMusicUri) {
        state.selectedMusicUri?.let { uri ->
            VideoViewerController(context, initialLooping = true).also {
                it.select(uri, autoplay = false)
                it.setVolume(state.musicVolume)
            }
        }
    }
    DisposableEffect(musicController) { onDispose { musicController?.close() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestState by rememberUpdatedState(state)
    val checkpoint by rememberUpdatedState(onPositionCheckpoint)
    DisposableEffect(controller, lifecycle) {
        controller?.pause()
        controller?.setLooping(true)
        previewPositionMillis = videoEditorDraftPosition(
            previewPositionMillis, state.trimStartMillis, state.trimEndMillis, state.durationMillis,
        )
        controller?.seekTo(previewPositionMillis)
        onDispose { controller?.pause() }
    }
    DisposableEffect(controller, musicController, lifecycle) {
        fun pauseAndCheckpoint() {
            controller?.pause()
            musicController?.pause()
            val current = if (controller?.state?.value is VideoViewerState.Ready) {
                controller.currentPositionMillis()
            } else null
            previewPositionMillis = videoEditorCheckpointPosition(
                current, previewPositionMillis, latestState.trimStartMillis,
                latestState.trimEndMillis, latestState.durationMillis,
            )
            checkpoint(previewPositionMillis)
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                pauseAndCheckpoint()
            }
        }
        lifecycle.addObserver(observer)
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) pauseAndCheckpoint()
        onDispose {
            lifecycle.removeObserver(observer)
            pauseAndCheckpoint()
        }
    }
    LaunchedEffect(controller, state.annotationTrackingCorrectionMillis) {
        state.annotationTrackingCorrectionMillis?.let { position ->
            previewPositionMillis = position
            onSeek(position)
            controller?.seekTo(position)
            controller?.pause()
        }
    }
    LaunchedEffect(
        controller,
        state.trimStartMillis,
        state.trimEndMillis,
        state.speed,
        state.originalAudioVolume,
        state.musicVolume,
        musicController,
        state.slowMotionSegments,
    ) {
        var appliedSpeed = Float.NaN
        var appliedVolume = Float.NaN
        while (true) {
            val controllerReady = controller?.state?.value as? VideoViewerState.Ready
            val position = if (controllerReady != null) controller?.currentPositionMillis() ?: previewPositionMillis
                else previewPositionMillis
            val trimEnd = state.trimEndMillis.takeIf { it > state.trimStartMillis }
                ?: state.durationMillis
            if (position < state.trimStartMillis || position >= trimEnd) {
                controller?.seekTo(state.trimStartMillis)
                previewPositionMillis = state.trimStartMillis
            } else {
                previewPositionMillis = position
            }
            val slowSegment = state.slowMotionSegments.firstOrNull {
                previewPositionMillis in it.startMillis until it.endMillis
            }
            val desiredSpeed = slowSegment?.speed ?: state.speed
            val desiredVolume = if (slowSegment?.audioMode == SlowMotionAudioMode.Muted) {
                0f
            } else state.originalAudioVolume
            if (controller != null && desiredSpeed != appliedSpeed) {
                controller.setPlaybackSpeed(desiredSpeed)
                appliedSpeed = desiredSpeed
            }
            if (controller != null && desiredVolume != appliedVolume) {
                controller.setVolume(desiredVolume)
                appliedVolume = desiredVolume
            }
            if (musicController != null) {
                musicController.setVolume(state.musicVolume)
                val musicPosition = musicController.currentPositionMillis()
                val desiredPosition = editedTimelinePosition(
                    previewPositionMillis,
                    state.trimStartMillis,
                    state.speed,
                    state.slowMotionSegments,
                )
                if (kotlin.math.abs(musicPosition - desiredPosition) > 350) {
                    musicController.seekTo(desiredPosition)
                }
                val mainReady = controller?.state?.value as? VideoViewerState.Ready
                if (mainReady?.isPlaying == true && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    musicController.play()
                } else musicController.pause()
            }
            delay(100)
        }
    }
    val realtimeColorLut = remember(controller) {
        controller?.let {
            RealtimeColorLut(
                VideoColorGradeEffects.buildPreviewCube(
                    VideoColorGrade(),
                    size = PreviewCubeSize,
                ),
            )
        }
    }
    val realtimeAnnotations = remember(controller) { controller?.let { VideoAnnotationEffect(emptyList()) } }
    var lastAppliedGeometry by remember(controller) { mutableStateOf<VideoGeometry?>(null) }
    // The effects pipeline letterboxes frames into the surface, so a forced Stretch has to resample
    // the preview frames too; Crop and Pad are drawn as overlays around the untouched frame.
    val previewStretchRatio = (state.output.aspect as? VideoAspectOverride.Forced)
        ?.takeIf { it.mode == VideoAspectMode.Stretch && !cropActive }
        ?.ratio
    LaunchedEffect(controller, realtimeColorLut, realtimeAnnotations, previewGeometry, previewStretchRatio) {
        if (controller != null && realtimeColorLut != null && realtimeAnnotations != null) {
            // Installing Media3 effects rebuilds the preview chain. Apply the initial geometry
            // immediately, then conflate rapid straighten/crop drags through coroutine cancellation.
            if (lastAppliedGeometry != null && lastAppliedGeometry != previewGeometry) {
                delay(GeometryPreviewDebounceMillis)
            }
            val stretch = previewStretchRatio?.let {
                listOf(Presentation.createForAspectRatio(it, Presentation.LAYOUT_STRETCH_TO_FIT))
            }.orEmpty()
            controller.setVideoEffects(
                VideoColorGradeEffects.geometryEffects(previewGeometry) + stretch + realtimeColorLut + realtimeAnnotations,
            )
            lastAppliedGeometry = previewGeometry
        }
    }
    LaunchedEffect(controller, realtimeAnnotations, state.annotations) {
        realtimeAnnotations?.updateLayers(state.annotations)
        controller?.refreshVideoFrame()
    }
    val gradePreviewRequests = remember(controller) {
        Channel<VideoGradePreviewRequest>(Channel.CONFLATED)
    }
    DisposableEffect(gradePreviewRequests) {
        onDispose { gradePreviewRequests.close() }
    }
    // LUT generation is CPU-bound and cannot be cancelled mid-cube. A single conflated consumer
    // prevents rapid slider events from creating stale work while still rendering during a drag.
    LaunchedEffect(state.colorGrade, state.activeCustomLut, comparingOriginal) {
        gradePreviewRequests.trySend(
            VideoGradePreviewRequest(
                if (comparingOriginal) state.colorGrade.copy(bypass = true) else state.colorGrade,
                state.activeCustomLut,
            ),
        )
    }
    LaunchedEffect(controller, gradePreviewRequests, realtimeColorLut) {
        for (request in gradePreviewRequests) {
            if (controller == null || realtimeColorLut == null) continue
            runCatching {
                val cube = withContext(Dispatchers.Default) {
                    VideoColorGradeEffects.buildPreviewCube(
                        request.grade,
                        request.customLut,
                        size = PreviewCubeSize,
                    )
                }
                realtimeColorLut.update(cube, request.grade, request.customLut)
                controller.refreshVideoFrame()
            }
        }
    }
    // The filmstrip decodes on its own, so a preview failure must not clear (and cancel) it.
    val sourceUri = (controller?.state?.collectAsState()?.value).let { viewerState ->
        when (viewerState) {
            is VideoViewerState.Ready -> viewerState.uri
            is VideoViewerState.Loading -> viewerState.uri
            is VideoViewerState.Failure -> viewerState.uri
            else -> null
        }
    }
    // Frames arrive one by one into fixed slots; empty slots render as placeholders (bug 6).
    val filmstripSlots = remember(sourceUri, state.durationMillis) {
        arrayOfNulls<android.graphics.Bitmap>(FilmstripFrameCount)
    }
    var filmstripFrames by remember(filmstripSlots) {
        mutableStateOf<List<android.graphics.Bitmap?>>(filmstripSlots.toList())
    }
    LaunchedEffect(filmstripSlots) {
        val uri = sourceUri ?: return@LaunchedEffect
        try {
            VideoFilmstripLoader.frames(context, uri, state.durationMillis, FilmstripFrameCount)
                .collect { (slot, frame) ->
                    filmstripSlots[slot]?.takeIf { it !== frame && !it.isRecycled }?.recycle()
                    filmstripSlots[slot] = frame
                    filmstripFrames = filmstripSlots.toList()
                }
        } catch (failure: Throwable) {
            // Missing frames stay placeholders; the editor works without them.
            if (failure is kotlinx.coroutines.CancellationException) throw failure
        }
    }
    DisposableEffect(filmstripSlots) {
        onDispose { filmstripSlots.forEach { if (it != null && !it.isRecycled) it.recycle() } }
    }
    val requestBack: () -> Unit = { if (state.isDirty) showDiscardDialog = true else onBack() }
    BackHandler(enabled = state.isDirty && !showExportSheet) { showDiscardDialog = true }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.video_editor_discard_title)) },
            text = { Text(stringResource(R.string.video_editor_discard_message)) },
            confirmButton = {
                TextButton(onClick = { showDiscardDialog = false; onBack() }) {
                    Text(stringResource(R.string.video_editor_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.video_editor_keep_editing))
                }
            },
        )
    }
    if (showExportSheet) {
        VideoExportSheet(
            state = state,
            onDismiss = { showExportSheet = false },
            onOutputQualityChange = onOutputQualityChange,
            onDynamicRangeChange = onDynamicRangeChange,
            onEditOutput = {
                showExportSheet = false
                selectedTab = VideoEditorTool.Output.index
            },
            onSaveCopy = {
                showExportSheet = false
                onSaveCopy()
            },
        )
    }
    val onTimelineSeek: (Long) -> Unit = { position ->
        previewPositionMillis = videoEditorDraftPosition(
            position, state.trimStartMillis, state.trimEndMillis, state.durationMillis,
        )
        checkpoint(previewPositionMillis)
        onSeek(previewPositionMillis)
    }
    fun seekBy(deltaMillis: Long, pause: Boolean) {
        if (pause) controller?.pause()
        val target = (previewPositionMillis + deltaMillis).coerceIn(0L, state.durationMillis.coerceAtLeast(0L))
        onTimelineSeek(target)
        controller?.seekTo(previewPositionMillis)
    }
    val isPlaying = (controller?.state?.collectAsState()?.value as? VideoViewerState.Ready)?.isPlaying == true
    val shortcuts: (MediaEditorShortcut) -> Boolean = { command ->
        when (command) {
            MediaEditorShortcut.PlayPause -> controller?.run { if (isPlaying) pause() else play() } != null
            MediaEditorShortcut.ShuttleForward -> controller?.play() != null
            MediaEditorShortcut.ShuttleStop -> controller?.pause() != null
            // Media3 cannot play backwards, so J shuttles back in one-second jumps.
            MediaEditorShortcut.ShuttleBack -> { seekBy(-ShortcutJumpMillis, pause = false); true }
            MediaEditorShortcut.StepBack -> { seekBy(-ShortcutFrameMillis, pause = true); true }
            MediaEditorShortcut.StepForward -> { seekBy(ShortcutFrameMillis, pause = true); true }
            MediaEditorShortcut.JumpBack -> { seekBy(-ShortcutJumpMillis, pause = false); true }
            MediaEditorShortcut.JumpForward -> { seekBy(ShortcutJumpMillis, pause = false); true }
            MediaEditorShortcut.MarkIn -> { onMarkSlowMotionIn(previewPositionMillis); true }
            MediaEditorShortcut.MarkOut -> state.slowMotionMarkInMillis?.let { onMarkSlowMotionOut(previewPositionMillis); true } ?: false
            MediaEditorShortcut.Undo -> state.canUndo.also { if (it) annotationActions.undo() }
            MediaEditorShortcut.Redo -> state.canRedo.also { if (it) annotationActions.redo() }
            MediaEditorShortcut.Cancel -> { requestBack(); true }
        }
    }
    // An export card needs room for its actions: in a short window, or with large text, it takes the timeline's
    // place and part of the preview's.
    val windowHeightAtNormalText = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp() / fontScale.coerceAtLeast(1f)
    }
    val exportNeedsRoom = state.isExporting && windowHeightAtNormalText < ExportComfortHeight
    val exportCard: @Composable () -> Unit = {
        VideoExportProgressCard(
            progress = state.exportProgress,
            phase = state.exportPhase,
            onCancel = onCancelExport,
            onContinueInBackground = onContinueInBackground,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GallerySpacing.Lg, vertical = if (exportNeedsRoom) GallerySpacing.Sm else GallerySpacing.Md),
        )
    }
    MediaEditorScaffold(
        modifier = modifier
            .mediaEditorShortcuts(shortcuts)
            .testTag("video-editor-screen")
            .semantics { testTagsAsResourceId = true },
        foldInfo = foldInfo,
        resizeDescription = stringResource(R.string.video_editor_resize_panels),
        stackedMediaWeight = 0.55f,
        stackedInspectorWeight = 1f,
        mediaAspect = sourceAspect,
        arrangement = arrangement,
        arrangementMediaFraction =
            if (exportNeedsRoom && arrangement != MediaEditorArrangement.Beside) {
                minOf(mediaFraction ?: ExportMediaFraction, ExportMediaFraction)
            } else {
                mediaFraction
            },
        onArrangementMediaFractionChange = layoutChoices::setMediaFraction,
        bottomBar = { barModifier ->
            Column(barModifier) {
                // The controls beside the media are too narrow for the card.
                if (state.isExporting) exportCard()
                VideoEditorToolBar(
                    selected = VideoEditorTool.fromIndex(selectedTab),
                    onSelect = { selectedTab = it.index },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        topBar = {
            MediaEditorTopBar(
                title = stringResource(R.string.video_editor_title),
                onCancel = requestBack,
                cancelLabel = stringResource(R.string.video_editor_cancel),
                actionLabel = stringResource(R.string.video_editor_export),
                onAction = { showExportSheet = true },
                actionEnabled = !state.isExporting,
                history = MediaEditorHistory(
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    onUndo = annotationActions.undo,
                    onRedo = annotationActions.redo,
                    undoLabel = stringResource(R.string.video_editor_undo_edit),
                    redoLabel = stringResource(R.string.video_editor_redo_edit),
                    undoTestTag = "video-editor-undo",
                    redoTestTag = "video-editor-redo",
                ),
                actionTestTag = "video-editor-export",
            )
        },
        media = { previewModifier ->
            VideoPreview(
                controller = controller,
                annotationsActive = VideoEditorTool.fromIndex(selectedTab) == VideoEditorTool.Draw,
                annotationTool = annotationTool,
                state = state,
                currentMillis = previewPositionMillis,
                compareEnabled = VideoEditorTool.fromIndex(selectedTab) == VideoEditorTool.Color &&
                    state.colorGrade.hasChanges,
                onCompareChange = { comparingOriginal = it },
                cropActive = cropActive,
                onGeometryChange = onGeometryChange,
                onAddAnnotation = annotationActions.add,
                onEraseAnnotations = { points ->
                    annotationActions.erase(points, previewPositionMillis)
                },
                onSaveFrame = { onSaveFrame(controller?.currentPositionMillis() ?: previewPositionMillis) },
                fill = fillPreview,
                onFillChange = layoutChoices::setFill,
                onArrangementChange = layoutChoices::chooseArrangement,
                modifier = previewModifier,
            )
        },
        // Beside the inspector the timeline stays under the preview, in the media pane.
        mediaSupport = { timelineModifier, layout ->
            if (!exportNeedsRoom || layout.isSideBySide) Surface(
                modifier = timelineModifier,
                color = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                VideoFilmstripTimeline(
                    frames = filmstripFrames,
                    durationMillis = state.durationMillis,
                    trimStartMillis = state.trimStartMillis,
                    trimEndMillis = state.trimEndMillis,
                    positionMillis = previewPositionMillis,
                    onSeek = onTimelineSeek,
                    onTrimChange = onTrimChange,
                    slowMotionSegments = state.slowMotionSegments,
                )
            }
        },
        inspector = { panelModifier, layout ->
            Surface(
                modifier = panelModifier.testTag(VideoEditorPanelTag),
                color = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                VideoEditingPanel(
                    state = state,
                    sideBySide = layout.isSideBySide,
                    showToolBar = !layout.toolsInBottomBar,
                    exportFillsPanel = layout.isSideBySide && windowHeightAtNormalText < ExportComfortHeightBeside,
                    cropEditing = cropEditing,
                    onCropEditingChange = { cropEditing = it },
                    thumbnailFrame = filmstripFrames.middleFrame(),
                    currentMillis = previewPositionMillis,
                    onSpeedChange = onSpeedChange,
                    onInterpolateSlowMotionChange = onInterpolateSlowMotionChange,
                    onOriginalVolumeChange = onOriginalVolumeChange,
                    onChooseMusic = onChooseMusic,
                    onRemoveMusic = onRemoveMusic,
                    onMusicVolumeChange = onMusicVolumeChange,
                    onColorGradeChange = onColorGradeChange,
                    onGeometryChange = onGeometryChange,
                    onImportLut = onImportLut,
                    onMarkSlowMotionIn = onMarkSlowMotionIn,
                    onMarkSlowMotionOut = onMarkSlowMotionOut,
                    onSelectSlowMotionSegment = onSelectSlowMotionSegment,
                    onUpdateSlowMotionSegment = onUpdateSlowMotionSegment,
                    onDeleteSlowMotionSegment = onDeleteSlowMotionSegment,
                    exportCard = exportCard.takeIf { state.isExporting && !layout.toolsInBottomBar },
                    onOutputSettingsChange = onOutputSettingsChange,
                    selectedTab = selectedTab,
                    onTabChange = { selectedTab = it },
                    annotationTool = annotationTool,
                    onAnnotationToolChange = { annotationTool = it },
                    annotationActions = annotationActions,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
    )
}
}

private val VideoAnnotationToolStateSaver = listSaver(
    save = { tool: VideoAnnotationToolState ->
        listOf(
            tool.shape.name,
            tool.appearance.name,
            tool.color.toArgb(),
            tool.strokeWidth,
            tool.opacity,
            tool.filled,
            tool.intensity,
            tool.eraser,
        )
    },
    restore = { values ->
        VideoAnnotationToolState(
            shape = com.librestatic.lightforge.core.annotation.AnnotationShape.valueOf(values[0] as String),
            appearance = com.librestatic.lightforge.core.annotation.AnnotationAppearance.valueOf(values[1] as String),
            color = Color(values[2] as Int),
            strokeWidth = values[3] as Float,
            opacity = values[4] as Float,
            filled = values[5] as Boolean,
            intensity = values[6] as Float,
            eraser = values[7] as Boolean,
        )
    },
)

/** The frame from the middle of the strip (or any loaded one) for thumbnails such as LUT previews. */
private fun List<android.graphics.Bitmap?>.middleFrame(): android.graphics.Bitmap? =
    getOrNull(size / 2) ?: firstOrNull { it != null }

private fun editedTimelinePosition(
    sourcePositionMillis: Long,
    trimStartMillis: Long,
    baseSpeed: Float,
    slowSegments: List<SlowMotionSegment>,
): Long {
    val target = sourcePositionMillis.coerceAtLeast(trimStartMillis)
    var cursor = trimStartMillis
    var outputMillis = 0.0
    slowSegments.forEach { segment ->
        if (target <= cursor) return outputMillis.toLong()
        val normalEnd = minOf(target, segment.startMillis)
        outputMillis += (normalEnd - cursor).coerceAtLeast(0) / baseSpeed.toDouble()
        if (target <= segment.startMillis) return outputMillis.toLong()
        val slowEnd = minOf(target, segment.endMillis)
        outputMillis += (slowEnd - segment.startMillis).coerceAtLeast(0) / segment.speed.toDouble()
        if (target <= segment.endMillis) return outputMillis.toLong()
        cursor = segment.endMillis
    }
    outputMillis += (target - cursor).coerceAtLeast(0) / baseSpeed.toDouble()
    return outputMillis.toLong()
}

@Composable
private fun VideoEditingPanel(
    state: VideoEditorContentState,
    sideBySide: Boolean,
    showToolBar: Boolean,
    cropEditing: Boolean,
    onCropEditingChange: (Boolean) -> Unit,
    thumbnailFrame: android.graphics.Bitmap?,
    currentMillis: Long,
    onSpeedChange: (Float) -> Unit,
    onInterpolateSlowMotionChange: (Boolean) -> Unit = {},
    onOriginalVolumeChange: (Float) -> Unit,
    onChooseMusic: () -> Unit,
    onRemoveMusic: () -> Unit,
    onMusicVolumeChange: (Float) -> Unit,
    onColorGradeChange: (VideoColorGrade) -> Unit,
    onGeometryChange: (VideoGeometry) -> Unit,
    onImportLut: () -> Unit,
    onMarkSlowMotionIn: (Long) -> Unit,
    onMarkSlowMotionOut: (Long) -> Unit,
    onSelectSlowMotionSegment: (String) -> Unit,
    onUpdateSlowMotionSegment: (SlowMotionSegment) -> Unit,
    onDeleteSlowMotionSegment: (String) -> Unit,
    exportCard: (@Composable () -> Unit)?,
    onOutputSettingsChange: (VideoOutputSettings) -> Unit,
    selectedTab: Int,
    onTabChange: (Int) -> Unit,
    annotationTool: VideoAnnotationToolState,
    onAnnotationToolChange: (VideoAnnotationToolState) -> Unit,
    annotationActions: VideoAnnotationActions,
    modifier: Modifier = Modifier,
    /** In a short window the tools and an export card do not fit in the panel together: the card goes alone. */
    exportFillsPanel: Boolean = false,
) {
    if (exportCard != null && exportFillsPanel) {
        Box(modifier, contentAlignment = Alignment.Center) { exportCard() }
        return
    }
    Column(modifier.fillMaxWidth()) {
        // Beside the media the tools wrap at the top of the inspector; stacked, they are the bottom
        // bar. Either way every tool stays reachable, also in short landscape windows (bug 5).
        if (sideBySide) {
            MediaEditorToolChips(
                tools = VideoEditorTool.entries.map { tool ->
                    MediaEditorToolChip(
                        key = tool.name,
                        label = stringResource(tool.label),
                        icon = tool.icon,
                        testTag = "video-editor-tool-${tool.name.lowercase()}",
                    )
                },
                selectedKey = VideoEditorTool.fromIndex(selectedTab).name,
                onSelect = { key -> onTabChange(VideoEditorTool.valueOf(key).index) },
                wrap = true,
                modifier = Modifier.padding(top = GallerySpacing.Md).testTag(VideoEditorToolBarTag),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = GallerySpacing.Lg),
            )
        }
        VideoControls(
            state = state,
            thumbnailFrame = thumbnailFrame,
            cropEditing = cropEditing,
            onCropEditingChange = onCropEditingChange,
            currentMillis = currentMillis,
            onSpeedChange = onSpeedChange,
            onInterpolateSlowMotionChange = onInterpolateSlowMotionChange,
            onOriginalVolumeChange = onOriginalVolumeChange,
            onChooseMusic = onChooseMusic,
            onRemoveMusic = onRemoveMusic,
            onMusicVolumeChange = onMusicVolumeChange,
            onColorGradeChange = onColorGradeChange,
            onGeometryChange = onGeometryChange,
            onImportLut = onImportLut,
            onMarkSlowMotionIn = onMarkSlowMotionIn,
            onMarkSlowMotionOut = onMarkSlowMotionOut,
            onSelectSlowMotionSegment = onSelectSlowMotionSegment,
            onUpdateSlowMotionSegment = onUpdateSlowMotionSegment,
            onDeleteSlowMotionSegment = onDeleteSlowMotionSegment,
            exportCard = exportCard,
            onOutputSettingsChange = onOutputSettingsChange,
            selectedTab = selectedTab,
            annotationTool = annotationTool,
            onAnnotationToolChange = onAnnotationToolChange,
            annotationActions = annotationActions,
            modifier = Modifier.weight(1f),
        )
        // The scaffold draws the bar itself when the preview sits beside this panel.
        if (!sideBySide && showToolBar) {
            VideoEditorToolBar(
                selected = VideoEditorTool.fromIndex(selectedTab),
                onSelect = { onTabChange(it.index) },
            )
        }
    }
}

@Composable
private fun VideoPreview(
    controller: VideoViewerController?,
    annotationsActive: Boolean,
    annotationTool: VideoAnnotationToolState,
    state: VideoEditorContentState,
    currentMillis: Long,
    compareEnabled: Boolean,
    onCompareChange: (Boolean) -> Unit,
    cropActive: Boolean,
    onGeometryChange: (VideoGeometry) -> Unit,
    onAddAnnotation: (VideoAnnotationLayer) -> Unit,
    onEraseAnnotations: (List<AnnotationPoint>) -> Unit,
    onSaveFrame: () -> Unit,
    fill: Boolean,
    onFillChange: (Boolean) -> Unit,
    onArrangementChange: (MediaEditorArrangement) -> Unit,
    modifier: Modifier,
) {
    // A new controller or geometry (rotate, flip, crop applied) starts over at its rest scale.
    val zoom = rememberMediaEditorZoomState(controller, state.geometry)
    // The crop handles live in unzoomed stage space, so cropping always works at 1x.
    val zoomEnabled = !cropActive
    LaunchedEffect(zoom, zoomEnabled) { if (!zoomEnabled) zoom.resetImmediately() }
    var contentSize by remember { mutableStateOf(IntSize.Zero) }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    // What "fill" covers: the whole output frame when one is forced, otherwise the video surface.
    var fillContentSize by remember { mutableStateOf(IntSize.Zero) }
    // Expanding the content is the zoom's rest scale, so overlays, gestures and resets all follow it.
    // While the stage is being resized its content keeps its laid-out size and is scaled instead.
    var stageScale by remember { mutableFloatStateOf(1f) }
    val coverScale = mediaEditorCoverScale(fillContentSize.toSize() * stageScale, stageSize.toSize())
    val fillAvailable = zoomEnabled && coverScale >= FillMinCoverScale
    val restScale = if (fill && fillAvailable) coverScale else 1f
    val animatedFill = remember(zoom) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(zoom, restScale, zoomEnabled) {
        // Only the toggle animates: a fresh state and a stage being resized follow at once.
        val toggled = animatedFill.value != null && animatedFill.value != fill
        if (fillContentSize != IntSize.Zero && stageSize != IntSize.Zero) animatedFill.value = fill
        zoom.setRestScale(restScale, animate = zoomEnabled && toggled)
    }
    Box(
        modifier
            .onSizeChanged { stageSize = it }
            .testTag(VideoEditorPreviewTag)
            .semantics {
                isTraversalGroup = true
                traversalIndex = 0f
            }
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        contentAlignment = Alignment.Center,
    ) {
        if (controller == null) {
            VideoOutputPreviewPlaceholder(state)
            Text(
                stringResource(R.string.video_editor_preview_unavailable),
                color = MaterialTheme.colorScheme.onSurface,
            )
            MediaEditorLayoutButtons(
                showFill = fillAvailable,
                fill = fill,
                onFillChange = onFillChange,
                onArrangementChange = onArrangementChange,
                testTagPrefix = "video-editor",
            )
            return
        }
        val description = stringResource(R.string.video_editor_preview_description)
        val viewerState by controller.state.collectAsState()
        // Set once the controller fell back to playback without Media3 effects (the effects graph
        // failed on this device). Edits then preview through a view transform instead.
        var plainPlayback by remember(controller) { mutableStateOf(false) }
        LaunchedEffect(viewerState) {
            val ready = viewerState as? VideoViewerState.Ready
            if (ready != null && !ready.videoEffectsActive) plainPlayback = true
        }
        key(controller) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .mediaEditorZoomGestures(
                        zoom,
                        enabled = zoomEnabled,
                        // One finger draws annotations, so only two fingers move the video there.
                        singleFingerPan = !annotationsActive,
                        doubleTapZoom = !annotationsActive,
                        maxScale = MEDIA_EDITOR_MAX_ZOOM * restScale,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                // Resizing a video surface is slow (a new buffer, and the effects graph rebuilds its
                // output), so a stage that is changing size, as while people drag the split, keeps
                // the size it was laid out with and is scaled to fit. It is laid out again once the
                // size settles.
                val stageNow = DpSize(maxWidth, maxHeight)
                var settledStage by remember { mutableStateOf(DpSize.Unspecified) }
                LaunchedEffect(stageNow) {
                    if (settledStage != DpSize.Unspecified) delay(StageSettleMillis)
                    settledStage = stageNow
                }
                val laidOutStage = settledStage.takeIf { it != DpSize.Unspecified } ?: stageNow
                val stageWidth = laidOutStage.width
                val stageHeight = laidOutStage.height
                val fitAspect = fillContentSize.takeIf { it.width > 0 && it.height > 0 }
                    ?.let { it.width.toFloat() / it.height }
                val resizeScale = when {
                    laidOutStage == stageNow -> 1f
                    fitAspect == null -> minOf(stageNow.width / stageWidth, stageNow.height / stageHeight)
                    else -> minOf(stageNow.width.value, stageNow.height.value * fitAspect) /
                        minOf(stageWidth.value, stageHeight.value * fitAspect).coerceAtLeast(1f)
                }
                SideEffect {
                    stageScale = resizeScale
                    zoom.updateSizes(
                        contentSize.toSize() * resizeScale,
                        Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
                    )
                }
                // Everything that must stay aligned with the picture zooms together.
                Box(
                    Modifier
                        .fillMaxSize()
                        .mediaEditorZoomLayer(zoom)
                        .requiredSize(stageWidth, stageHeight)
                        .graphicsLayer {
                            scaleX = resizeScale
                            scaleY = resizeScale
                        },
                    contentAlignment = Alignment.Center,
                ) {
                // While cropping, the surface must be exactly the whole source frame: the overlay maps
                // its own bounds onto the source, and the player's reported size can lag or differ
                // (effects rebuild), which letterboxes the frame inside a larger surface.
                val sourceFrameAspect = if (cropActive) {
                    state.copy(geometry = VideoGeometry()).editedSourceAspect()
                } else null
                // The edited frame's own aspect comes first: with effects on, the player can report
                // the size of the surface it draws into, which pins the surface to the whole stage
                // and leaves nothing for "fill" to expand. Plain playback shows the unedited frame.
                val videoAspectRatio = sourceFrameAspect
                    ?: state.editedSourceAspect()?.takeIf { !plainPlayback && it > 0f }
                    ?: (viewerState as? VideoViewerState.Ready)?.aspectRatio
                val containerAspectRatio = stageWidth.value / stageHeight.value.coerceAtLeast(1f)
                // A forced output aspect reshapes the frame; crop editing keeps the untouched one.
                val outputBoxes = if (cropActive) null else videoOutputPreviewBoxes(state, videoAspectRatio, stageWidth.value, stageHeight.value)
                val baseSurfaceModifier = if (outputBoxes != null) {
                    Modifier.size(outputBoxes.videoWidth.dp, outputBoxes.videoHeight.dp)
                } else if (videoAspectRatio != null && videoAspectRatio > 0f) {
                    if (videoAspectRatio >= containerAspectRatio) {
                        Modifier.fillMaxWidth().aspectRatio(videoAspectRatio)
                    } else {
                        Modifier.fillMaxHeight().aspectRatio(
                            videoAspectRatio,
                            matchHeightConstraintsFirst = true,
                        )
                    }
                } else {
                    Modifier.fillMaxSize()
                }
                // While cropping, inset the frame so its edge handles are not under the system back
                // gesture zone; the overlay shares this modifier, so it stays aligned with the video.
                val surfaceModifier = if (cropActive) {
                    Modifier.padding(horizontal = 24.dp).then(baseSurfaceModifier)
                } else {
                    baseSurfaceModifier
                }
                val density = LocalDensity.current
                SideEffect {
                    fillContentSize = outputBoxes
                        ?.let { IntSize((it.frameWidth * density.density).roundToInt(), (it.frameHeight * density.density).roundToInt()) }
                        ?: contentSize
                }
                outputBoxes?.let { VideoOutputPadBars(it) }
                if (plainPlayback) {
                    // A TextureView, unlike a SurfaceView, follows the layer's rotation and mirror.
                    val geometry = if (cropActive) VideoGeometry() else state.geometry
                    val aspect = videoAspectRatio?.takeIf { it > 0f } ?: containerAspectRatio
                    val frameWidth = if (aspect >= containerAspectRatio) stageWidth.value else stageHeight.value * aspect
                    val frameHeight = if (aspect >= containerAspectRatio) stageWidth.value / aspect else stageHeight.value
                    val transform = fallbackPreviewTransform(
                        geometry, frameWidth, frameHeight, stageWidth.value, stageHeight.value,
                    )
                    val textureModifier = Modifier
                        .graphicsLayer {
                            rotationZ = transform.rotationZ
                            scaleX = transform.scaleX
                            scaleY = transform.scaleY
                        }
                        .semantics { contentDescription = description }
                    if (geometry.rotationDegrees % 90f == 0f) {
                        AndroidView(
                            factory = { context -> TextureView(context).also(controller::attachTextureView) },
                            modifier = surfaceModifier.onSizeChanged { contentSize = it }.then(textureModifier),
                        )
                    } else {
                        // Straightening zooms past the frame's edges; clip to the frame like the export.
                        Box(
                            Modifier.size(transform.clipWidth.dp, transform.clipHeight.dp).clipToBounds(),
                            contentAlignment = Alignment.Center,
                        ) {
                            AndroidView(
                                factory = { context -> TextureView(context).also(controller::attachTextureView) },
                                modifier = Modifier.onSizeChanged { contentSize = it }.requiredSize(frameWidth.dp, frameHeight.dp).then(textureModifier),
                            )
                        }
                    }
                } else {
                    AndroidView(
                        factory = { context ->
                            SurfaceView(context).also { view ->
                                controller.attachSurface(view)
                                // The effects graph only draws when a frame arrives, and the system
                                // keeps a resized surface at its old bounds until a buffer of the new
                                // size is queued. Redraw the paused frame so a layout change shows.
                                view.holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) = Unit
                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                        view.post { controller.refreshVideoFrame() }
                                    }
                                    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
                                })
                            }
                        },
                        modifier = surfaceModifier
                            .onSizeChanged { contentSize = it }
                            .semantics { contentDescription = description },
                    )
                }
                // The annotation effect draws into the edited frame (display aspect, after crop and
                // rotation), which the player fits inside its surface. The player can report a
                // different aspect than that frame (for example without the pixel aspect ratio), so
                // the surface may be larger than the picture and strokes land off the finger.
                // Size the gesture layer to the picture itself so normalized points match the export.
                val pictureAspect = state.editedSourceAspect()?.takeIf { it > 0f }
                val gestureModifier = if (pictureAspect == null || outputBoxes != null || cropActive || plainPlayback) {
                    surfaceModifier
                } else if (pictureAspect >= containerAspectRatio) {
                    Modifier.fillMaxWidth().aspectRatio(pictureAspect)
                } else {
                    Modifier.fillMaxHeight().aspectRatio(pictureAspect, matchHeightConstraintsFirst = true)
                }
                VideoAnnotationGestureLayer(
                    enabled = annotationsActive,
                    tool = annotationTool,
                    startMillis = state.trimStartMillis,
                    endMillis = state.trimEndMillis.takeIf { it > state.trimStartMillis }
                        ?: state.durationMillis,
                    selectedLayer = state.annotations.firstOrNull { it.id == state.selectedAnnotationId },
                    currentMillis = currentMillis,
                    onAdd = {
                        controller.pause()
                        onAddAnnotation(it)
                    },
                    onErase = onEraseAnnotations,
                    modifier = gestureModifier,
                )
                outputBoxes?.let { VideoOutputCropMask(it) }
                if (cropActive) {
                    VideoCropOverlay(
                        geometry = state.geometry,
                        onGeometryChange = onGeometryChange,
                        modifier = surfaceModifier,
                    )
                }
                }
                MediaEditorZoomResetChip(zoom, Modifier.align(Alignment.TopEnd).padding(12.dp))
            }
        }
        when (val current = viewerState) {
            is VideoViewerState.Ready -> Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledIconButton(
                    onClick = { if (current.isPlaying) controller.pause() else controller.play() },
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        if (current.isPlaying) GalleryIcons.Pause else GalleryIcons.Play,
                        contentDescription = stringResource(
                            if (current.isPlaying) R.string.video_editor_pause else R.string.video_editor_play,
                        ),
                    )
                }
                FilledTonalIconButton(
                    onClick = onSaveFrame,
                    enabled = !current.isPlaying,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.testTag("video-editor-save-frame"),
                ) {
                    Icon(GalleryIcons.Camera, contentDescription = stringResource(R.string.video_editor_save_frame))
                }
                FilledIconToggleButton(
                    checked = current.isLooping,
                    onCheckedChange = controller::setLooping,
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(
                        GalleryIcons.Repeat,
                        contentDescription = stringResource(
                            if (current.isLooping) {
                                R.string.video_editor_disable_loop
                            } else {
                                R.string.video_editor_enable_loop
                            },
                        ),
                    )
                }
            }
            is VideoViewerState.Failure -> Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Text(
                    stringResource(R.string.video_editor_preview_failed),
                    Modifier.padding(horizontal = GallerySpacing.Md, vertical = GallerySpacing.Sm),
                )
            }
            VideoViewerState.Idle, is VideoViewerState.Loading -> GalleryLoadingIndicator()
            VideoViewerState.Released -> Unit
        }
        if ((viewerState as? VideoViewerState.Ready)?.usedSoftwareDecoder == true) {
            Text(
                text = stringResource(R.string.video_editor_software_decoder_warning),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(GallerySpacing.Md)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
                    .padding(horizontal = GallerySpacing.Md, vertical = GallerySpacing.Sm),
            )
        }
        MediaEditorLayoutButtons(
            showFill = fillAvailable,
            fill = fill,
            onFillChange = onFillChange,
            onArrangementChange = onArrangementChange,
            testTagPrefix = "video-editor",
        )
        if (compareEnabled) {
            CompareOriginalButton(
                onCompareChange = onCompareChange,
                modifier = Modifier.align(Alignment.BottomStart).padding(GallerySpacing.Md),
            )
        }
        DisposableEffect(controller) {
            onDispose {
                controller.attachSurface(null)
                controller.attachTextureView(null)
            }
        }
    }
}

/** Shows the original while pressed: hold to compare, release to return to the graded video. */
@Composable
private fun CompareOriginalButton(onCompareChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    LaunchedEffect(pressed) { onCompareChange(pressed) }
    DisposableEffect(Unit) { onDispose { onCompareChange(false) } }
    Surface(
        onClick = {},
        interactionSource = interactionSource,
        modifier = modifier.heightIn(min = 48.dp).testTag("video-editor-compare"),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Row(
            Modifier.padding(horizontal = GallerySpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            Icon(GalleryIcons.Palette, contentDescription = null)
            Text(stringResource(R.string.video_editor_hold_compare), style = MaterialTheme.typography.labelLarge)
        }
    }
}

internal val WideColorControlsBreakpoint = 480.dp
internal val WideLogWheelsBreakpoint = 600.dp
/** Filling is offered once it would enlarge the picture by at least this much. */
private const val FillMinCoverScale = 1.02f

/** How long the preview stage must keep its size before the video surface is laid out again. */
private const val StageSettleMillis = 140L
private const val VideoEditorPreviewTag = "video-editor-preview"
private const val VideoEditorPanelTag = "video-editor-panel"
private const val VideoExportSheetTag = "video-export-sheet"
private const val VideoExportSaveCopyTag = "video-export-save-copy"
/** Below this height an export card takes the timeline's place. */
private val ExportComfortHeight = 720.dp

/** The same for a panel beside the media, where the card takes the place of the tools. */
private val ExportComfortHeightBeside = 480.dp

/** The preview's share of a short stacked body while a video is exported. */
private const val ExportMediaFraction = 0.35f
private const val VideoExportProgressCardTag = "video-export-progress-card"
private const val VideoExportProgressIndicatorTag = "video-export-progress-indicator"

@Composable
private fun VideoControls(
    state: VideoEditorContentState,
    thumbnailFrame: android.graphics.Bitmap?,
    cropEditing: Boolean,
    onCropEditingChange: (Boolean) -> Unit,
    currentMillis: Long,
    onSpeedChange: (Float) -> Unit,
    onInterpolateSlowMotionChange: (Boolean) -> Unit = {},
    onOriginalVolumeChange: (Float) -> Unit,
    onChooseMusic: () -> Unit,
    onRemoveMusic: () -> Unit,
    onMusicVolumeChange: (Float) -> Unit,
    onColorGradeChange: (VideoColorGrade) -> Unit,
    onGeometryChange: (VideoGeometry) -> Unit,
    onImportLut: () -> Unit,
    onMarkSlowMotionIn: (Long) -> Unit,
    onMarkSlowMotionOut: (Long) -> Unit,
    onSelectSlowMotionSegment: (String) -> Unit,
    onUpdateSlowMotionSegment: (SlowMotionSegment) -> Unit,
    onDeleteSlowMotionSegment: (String) -> Unit,
    exportCard: (@Composable () -> Unit)?,
    onOutputSettingsChange: (VideoOutputSettings) -> Unit,
    selectedTab: Int,
    annotationTool: VideoAnnotationToolState,
    onAnnotationToolChange: (VideoAnnotationToolState) -> Unit,
    annotationActions: VideoAnnotationActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(top = GallerySpacing.Xs)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (VideoEditorTool.fromIndex(selectedTab)) {
                VideoEditorTool.Speed -> SpeedControls(
                    state = state,
                    currentMillis = currentMillis,
                    onSpeedChange = onSpeedChange,
                    onInterpolateSlowMotionChange = onInterpolateSlowMotionChange,
                    onMarkIn = onMarkSlowMotionIn,
                    onMarkOut = onMarkSlowMotionOut,
                    onSelect = onSelectSlowMotionSegment,
                    onUpdate = onUpdateSlowMotionSegment,
                    onDelete = onDeleteSlowMotionSegment,
                    modifier = Modifier.fillMaxSize(),
                )
                VideoEditorTool.Audio -> AudioControls(state, onOriginalVolumeChange, Modifier.fillMaxSize())
                VideoEditorTool.Music -> MusicControls(
                    state = state,
                    onChooseMusic = onChooseMusic,
                    onRemoveMusic = onRemoveMusic,
                    onMusicVolumeChange = onMusicVolumeChange,
                    modifier = Modifier.fillMaxSize(),
                )
                VideoEditorTool.Color -> ColorControls(state, thumbnailFrame, onColorGradeChange, onImportLut, Modifier.fillMaxSize())
                VideoEditorTool.Transform -> TransformControls(state.geometry, cropEditing, onCropEditingChange, onGeometryChange, Modifier.fillMaxSize())
                VideoEditorTool.Draw -> VideoAnnotationControls(
                    state = state,
                    currentMillis = currentMillis,
                    tool = annotationTool,
                    onToolChange = onAnnotationToolChange,
                    onSelect = annotationActions.select,
                    onUpdate = annotationActions.update,
                    onDelete = annotationActions.delete,
                    onMove = annotationActions.move,
                    onClear = annotationActions.clear,
                    onUndo = annotationActions.undo,
                    onRedo = annotationActions.redo,
                    onAddKeyframe = annotationActions.addKeyframe,
                    onTrack = annotationActions.track,
                    onCancelTracking = annotationActions.cancelTracking,
                    modifier = Modifier.fillMaxSize(),
                )
                VideoEditorTool.Output -> VideoOutputControls(state, onOutputSettingsChange, Modifier.fillMaxSize())
            }
            // Floats over the controls: a notice coming and going must not move them.
            VideoEditorNotice(
                message = state.statusMessage.takeIf { !state.isExporting },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        exportCard?.invoke()
    }
}

@Composable
internal fun VideoExportProgressCard(
    progress: Float?,
    phase: VideoExportPhase?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onContinueInBackground: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.testTag(VideoExportProgressCardTag),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(GallerySpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            // With little height the texts scroll; the actions are always in sight.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.video_editor_export_in_progress),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(phase.exportLabel()),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    progress?.let { value ->
                        Text(
                            stringResource(
                                R.string.video_editor_export_progress_percent,
                                (value.coerceIn(0f, 1f) * 100f).toInt(),
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = GallerySpacing.Xs)
                        .testTag(VideoExportProgressIndicatorTag),
                ) {
                    progress?.let { value ->
                        GalleryProgressIndicator(
                            progress = { value.coerceIn(0f, 1f) },
                        )
                    } ?: GalleryIndeterminateProgressIndicator()
                }
                if (onContinueInBackground != null) {
                    Text(stringResource(R.string.video_export_background_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
            ExportActions(
                onCancel = onCancel,
                onContinueInBackground = onContinueInBackground,
                cancelTag = "video-export-cancel",
                backgroundTag = "video-export-background",
            )
        }
    }
}

@StringRes
private fun VideoExportPhase?.exportLabel(): Int = when (this) {
    VideoExportPhase.GeneratingFrames -> R.string.video_editor_export_generating_frames
    VideoExportPhase.Rendering -> R.string.video_editor_export_rendering
    VideoExportPhase.Publishing -> R.string.video_editor_export_publishing
    VideoExportPhase.Verifying -> R.string.video_editor_export_verifying
    VideoExportPhase.Completed -> R.string.video_editor_copy_saved
    VideoExportPhase.Preparing, null -> R.string.video_editor_export_preparing
}

@Composable
internal fun LogWheelControls(
    @StringRes label: Int,
    icon: ImageVector,
    wheel: LogWheel,
    onChange: (LogWheel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.padding(GallerySpacing.Md),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                EditorSliderIcon(icon)
                Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
            }
            GradeSlider(stringResource(R.string.video_editor_level), wheel.level, -1f..1f, sliderIcon(GalleryIcons.AdjustLevel)) {
                onChange(wheel.copy(level = it))
            }
            GradeSlider(stringResource(R.string.video_editor_band_red), wheel.red, -1f..1f, colorSwatch(ChannelRed)) {
                onChange(wheel.copy(red = it))
            }
            GradeSlider(stringResource(R.string.video_editor_band_green), wheel.green, -1f..1f, colorSwatch(ChannelGreen)) {
                onChange(wheel.copy(green = it))
            }
            GradeSlider(stringResource(R.string.video_editor_band_blue), wheel.blue, -1f..1f, colorSwatch(ChannelBlue)) {
                onChange(wheel.copy(blue = it))
            }
        }
    }
}

@Composable
internal fun GradeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    leading: (@Composable () -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    var liveValue by remember(label) { mutableFloatStateOf(value) }
    LaunchedEffect(value) { liveValue = value }
    if (range.start < 0f && range.endInclusive > 0f) {
        // Bidirectional grades (exposure, contrast, wheels, hue…): centred fill and a detent at 0.
        EditorAdjustmentSlider(
            label = label,
            value = liveValue,
            onValueChange = {
                liveValue = it
                onChange(it)
            },
            valueRange = range,
            displayValue = { EditorAdjustmentSliderRules.format(it, 0f, decimals = if (range.endInclusive > 10f) 0 else 2) },
            modifier = Modifier.fillMaxWidth(),
            leading = leading,
        )
        return
    }
    Column {
        EditorSliderHeader(label = label, value = "%.2f".format(liveValue), leading = leading)
        Slider(
            value = liveValue,
            onValueChange = {
                liveValue = it
                onChange(it)
            },
            valueRange = range,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoExportSheet(
    state: VideoEditorContentState,
    onDismiss: () -> Unit,
    onOutputQualityChange: (VideoOutputQuality) -> Unit,
    onDynamicRangeChange: (VideoDynamicRange) -> Unit,
    onEditOutput: () -> Unit,
    onSaveCopy: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Open fully so the primary Save copy action is never hidden below a half-height sheet.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(VideoExportSheetTag),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = GallerySpacing.Lg)) {
            ExportControls(
                state = state,
                onQualitySelected = onOutputQualityChange,
                onDynamicRangeSelected = onDynamicRangeChange,
                onEditOutput = onEditOutput,
                modifier = Modifier.weight(1f, fill = false),
            )
            Button(
                onClick = onSaveCopy,
                enabled = !state.isExporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GallerySpacing.Lg)
                    .heightIn(min = 48.dp)
                    .testTag(VideoExportSaveCopyTag),
            ) {
                Text(stringResource(R.string.video_editor_save_copy))
            }
        }
    }
}

// SegmentedButton measures its label at the full button width and adds the selected checkmark
// beside it, so long labels ("H.264 · compatible de 8 bits") ran past the border on phones. These
// rows drop the checkmark (the filled container and Selected semantics mark the choice) and use a
// tighter horizontal padding so every locale fits on one line at ~400 dp; larger fonts wrap.
private val ExportSegmentPadding = PaddingValues(horizontal = GallerySpacing.Sm, vertical = GallerySpacing.Sm)

@Composable
private fun ExportSegmentLabel(text: String) {
    Text(text, maxLines = 3, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun ExportControls(
    state: VideoEditorContentState,
    onQualitySelected: (VideoOutputQuality) -> Unit,
    onDynamicRangeSelected: (VideoDynamicRange) -> Unit,
    onEditOutput: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The Output tool's codec wins: with HEVC this toggle only picks the bit depth, and with H.264
    // or AV1 it does not apply, so it is replaced by a note instead of showing a contradiction.
    val codec = state.output.codec
    val qualityLabel: (VideoOutputQuality) -> Int = { quality ->
        when {
            quality == VideoOutputQuality.HevcMain10 -> R.string.video_editor_hevc_10bit
            codec == VideoOutputCodec.Hevc -> R.string.video_editor_hevc_8bit
            else -> R.string.video_editor_h264
        }
    }
    val estimate = state.outputEstimate()
    val codecLabel = when (codec) {
        VideoOutputCodec.Auto, VideoOutputCodec.Hevc -> stringResource(qualityLabel(state.outputQuality))
        else -> (estimate?.plan?.codec ?: codec).displayName()
    }
    val rangeLabel: (VideoDynamicRange) -> Int = { dynamicRange ->
        when (dynamicRange) {
            VideoDynamicRange.SdrRec709 -> R.string.video_editor_dynamic_range_sdr
            VideoDynamicRange.HdrHlg -> R.string.video_editor_dynamic_range_hlg
            VideoDynamicRange.Hdr10Pq -> R.string.video_editor_dynamic_range_hdr10
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = GallerySpacing.Lg, vertical = GallerySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
    ) {
        Text(stringResource(R.string.video_editor_output_quality), style = MaterialTheme.typography.titleSmall)
        if (codec == VideoOutputCodec.Auto || codec == VideoOutputCodec.Hevc) {
            val qualities = VideoOutputQuality.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                qualities.forEachIndexed { index, quality ->
                    SegmentedButton(
                        colors = editorSegmentedButtonColors(),
                        selected = state.outputQuality == quality,
                        onClick = { onQualitySelected(quality) },
                        enabled = quality != VideoOutputQuality.HevcMain10 || state.isHevcMain10Available,
                        shape = SegmentedButtonDefaults.itemShape(index, qualities.size),
                        icon = {},
                        contentPadding = ExportSegmentPadding,
                        label = { ExportSegmentLabel(stringResource(qualityLabel(quality))) },
                    )
                }
            }
            if (!state.isHevcMain10Available) Text(
                stringResource(R.string.video_editor_hevc_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                stringResource(R.string.video_editor_output_codec_set, codecLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("video-export-codec-from-output"),
            )
        }
        Text(stringResource(R.string.video_editor_dynamic_range), style = MaterialTheme.typography.titleSmall)
        val ranges = VideoDynamicRange.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ranges.forEachIndexed { index, dynamicRange ->
                SegmentedButton(
                    colors = editorSegmentedButtonColors(),
                    selected = state.dynamicRange == dynamicRange,
                    onClick = { onDynamicRangeSelected(dynamicRange) },
                    enabled = when (dynamicRange) {
                        VideoDynamicRange.SdrRec709 -> true
                        VideoDynamicRange.HdrHlg -> state.isHlgExportAvailable
                        VideoDynamicRange.Hdr10Pq -> state.isHdr10ExportAvailable
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, ranges.size),
                    icon = {},
                    contentPadding = ExportSegmentPadding,
                    label = { ExportSegmentLabel(stringResource(rangeLabel(dynamicRange))) },
                )
            }
        }
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Column(Modifier.fillMaxWidth().padding(GallerySpacing.Md), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
                val length = state.outputLengthMillis()
                Text(
                    stringResource(
                        R.string.video_editor_export_summary,
                        formatVideoEditorShortTime(length),
                        codecLabel,
                        stringResource(rangeLabel(state.dynamicRange)),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(
                        if (state.dynamicRange == VideoDynamicRange.SdrRec709) {
                            R.string.video_editor_dynamic_range_sdr_description
                        } else {
                            R.string.video_editor_dynamic_range_hdr_description
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (!state.isHlgExportAvailable && !state.isHdr10ExportAvailable) Text(
            stringResource(R.string.video_editor_hdr_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VideoOutputExportRow(state, estimate, onEditOutput)
    }
}

/** The Output tool's result in the export sheet, with a shortcut to change it. */
@Composable
private fun VideoOutputExportRow(
    state: VideoEditorContentState,
    estimate: VideoOutputEstimate?,
    onEditOutput: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = GallerySpacing.Md, end = GallerySpacing.Xs, top = GallerySpacing.Xs, bottom = GallerySpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = GallerySpacing.Xs)) {
                Text(stringResource(R.string.video_editor_output_settings), style = MaterialTheme.typography.titleSmall)
                Text(
                    videoOutputResultSummary(state.output, estimate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                estimate?.plan?.adjustments?.forEach { adjustment ->
                    Text(
                        videoOutputReason(adjustment, state.output.codec),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = onEditOutput,
                modifier = Modifier.heightIn(min = 48.dp).testTag("video-export-edit-output"),
            ) { Text(stringResource(R.string.video_editor_output_change)) }
        }
    }
}

@Composable
private fun TransformControls(
    geometry: VideoGeometry,
    cropEditing: Boolean,
    onCropEditingChange: (Boolean) -> Unit,
    onChange: (VideoGeometry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fineRotation = VideoStraighten.fineDegrees(geometry.rotationDegrees)
    val quarterRotation = VideoStraighten.quarterTurnDegrees(geometry.rotationDegrees)
    val horizontalCropDescription = stringResource(R.string.video_editor_crop_horizontal)
    val verticalCropDescription = stringResource(R.string.video_editor_crop_vertical)
    val straightenDescription = stringResource(R.string.video_editor_straighten)
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(GallerySpacing.Md),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
    ) {
        // Quick actions first: they are what most edits need, and the sliders are fine-tuning.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
        ) {
            FilterChip(
                colors = editorFilterChipColors(),
                selected = cropEditing,
                onClick = { onCropEditingChange(!cropEditing) },
                label = { Text(stringResource(R.string.video_editor_crop)) },
                leadingIcon = { Icon(GalleryIcons.Crop, contentDescription = null) },
                modifier = EditorChipModifier,
            )
            OutlinedButton(onClick = {
                val rotated = normalizeVideoRotation(geometry.rotationDegrees + 90f)
                onChange(geometry.copy(rotationDegrees = rotated))
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                // The preview and the export turn the frame counter-clockwise for +90°.
                Icon(GalleryIcons.RotateLeft, contentDescription = null)
                Text(stringResource(R.string.video_editor_rotate_90), modifier = Modifier.padding(start = GallerySpacing.Xs))
            }
            FilterChip(
                colors = editorFilterChipColors(),
                selected = geometry.flipHorizontal,
                onClick = { onChange(geometry.copy(flipHorizontal = !geometry.flipHorizontal)) },
                label = { Text(stringResource(R.string.video_editor_flip_horizontal)) },
                leadingIcon = { Icon(GalleryIcons.SwapHoriz, contentDescription = null) },
                modifier = EditorChipModifier,
            )
            TextButton(
                onClick = { onChange(VideoGeometry()) },
                enabled = geometry != VideoGeometry(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.video_editor_reset_transform)) }
        }
        if (cropEditing) Text(
            stringResource(R.string.video_editor_crop_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.video_editor_crop_horizontal), style = MaterialTheme.typography.labelLarge)
        RangeSlider(
            value = geometry.left..geometry.right,
            onValueChange = {
                val left = it.start.coerceAtMost(it.endInclusive - 0.02f).coerceAtLeast(0f)
                val right = it.endInclusive.coerceAtLeast(left + 0.02f).coerceAtMost(1f)
                onChange(geometry.copy(left = left, right = right))
            },
            valueRange = 0f..1f,
            modifier = Modifier.semantics {
                contentDescription = horizontalCropDescription
            },
        )
        Text(stringResource(R.string.video_editor_crop_vertical), style = MaterialTheme.typography.labelLarge)
        RangeSlider(
            value = geometry.top..geometry.bottom,
            onValueChange = {
                val top = it.start.coerceAtMost(it.endInclusive - 0.02f).coerceAtLeast(0f)
                val bottom = it.endInclusive.coerceAtLeast(top + 0.02f).coerceAtMost(1f)
                onChange(geometry.copy(top = top, bottom = bottom))
            },
            valueRange = 0f..1f,
            modifier = Modifier.semantics {
                contentDescription = verticalCropDescription
            },
        )
        Text(stringResource(R.string.video_editor_straighten), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = fineRotation,
            onValueChange = {
                onChange(geometry.copy(rotationDegrees = normalizeVideoRotation(quarterRotation + it)))
            },
            valueRange = -45f..45f,
            modifier = Modifier.semantics {
                contentDescription = straightenDescription
            },
        )
    }
}

private fun normalizeVideoRotation(value: Float): Float {
    var result = value
    while (result > 315f) result -= 360f
    while (result < -45f) result += 360f
    return result
}

/** Slow-motion marker positions, rounded to the nearest second like the duration badge. */
internal fun formatMillis(value: Long): String {
    val seconds = ((value + 500) / 1_000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** Decorative leading icon for [GradeSlider]. */
internal fun sliderIcon(icon: ImageVector): @Composable () -> Unit = { EditorSliderIcon(icon) }

/** Leading color dot for [GradeSlider], naming the channel or band it changes. */
internal fun colorSwatch(color: Color): @Composable () -> Unit = { EditorColorSwatch(color) }

// Primary-wheel channel colors: data indicators, so fixed hues rather than theme roles.
internal val ChannelRed = Color.hsv(0f, 0.8f, 0.92f)
internal val ChannelGreen = Color.hsv(120f, 0.8f, 0.75f)
internal val ChannelBlue = Color.hsv(225f, 0.8f, 0.95f)

/** The hue a band is centred on, as the grade shader sees it (`ordinal × 45°`). */
internal fun HueBand.indicatorColor(): Color = Color.hsv(ordinal * 45f, 0.8f, 0.92f)

@StringRes
internal fun HueBand.labelResource(): Int = when (this) {
    HueBand.Red -> R.string.video_editor_band_red
    HueBand.Orange -> R.string.video_editor_band_orange
    HueBand.Yellow -> R.string.video_editor_band_yellow
    HueBand.Green -> R.string.video_editor_band_green
    HueBand.Cyan -> R.string.video_editor_band_cyan
    HueBand.Blue -> R.string.video_editor_band_blue
    HueBand.Purple -> R.string.video_editor_band_purple
    HueBand.Magenta -> R.string.video_editor_band_magenta
}

@StringRes
internal fun BuiltInLook.labelResource(): Int = when (this) {
    BuiltInLook.None -> R.string.video_editor_look_none
    BuiltInLook.Clean709 -> R.string.video_editor_look_clean
    BuiltInLook.WarmFilm -> R.string.video_editor_look_warm
    BuiltInLook.CoolFilm -> R.string.video_editor_look_cool
    BuiltInLook.Bleach -> R.string.video_editor_look_bleach
    BuiltInLook.TealOrange -> R.string.video_editor_look_teal_orange
    BuiltInLook.Monochrome -> R.string.video_editor_look_monochrome
}

@StringRes
fun LogInputProfile.labelResource(): Int = when (this) {
    LogInputProfile.Standard -> R.string.video_editor_profile_standard
    LogInputProfile.AppleLog -> R.string.video_editor_profile_apple_log
    LogInputProfile.SonySLog2 -> R.string.video_editor_profile_sony_slog2
    LogInputProfile.SonySLog3 -> R.string.video_editor_profile_sony_slog3
    LogInputProfile.CanonLog2 -> R.string.video_editor_profile_canon_log2
    LogInputProfile.CanonLog3 -> R.string.video_editor_profile_canon_log3
    LogInputProfile.PanasonicVLog -> R.string.video_editor_profile_panasonic_vlog
    LogInputProfile.DjiDLog -> R.string.video_editor_profile_dji_dlog
    LogInputProfile.FujifilmFLog -> R.string.video_editor_profile_fujifilm_flog
    LogInputProfile.FujifilmFLog2 -> R.string.video_editor_profile_fujifilm_flog2
    LogInputProfile.NikonNLog -> R.string.video_editor_profile_nikon_nlog
    LogInputProfile.BlackmagicFilmGen5 -> R.string.video_editor_profile_blackmagic_film_gen5
    LogInputProfile.ArriLogC3 -> R.string.video_editor_profile_arri_logc3
    LogInputProfile.ArriLogC4 -> R.string.video_editor_profile_arri_logc4
    LogInputProfile.RedLog3G10 -> R.string.video_editor_profile_red_log3g10
    LogInputProfile.OpenCineLog2Hlg -> R.string.video_editor_profile_opencine_log2_hlg
    LogInputProfile.OpenCineLog2Hfr -> R.string.video_editor_profile_opencine_log2_hfr
}
