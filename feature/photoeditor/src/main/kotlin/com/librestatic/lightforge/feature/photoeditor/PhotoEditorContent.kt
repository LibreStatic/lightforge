package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.foundation.lazy.rememberLazyListState
import com.librestatic.lightforge.core.designsystem.sidewaysFade
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.size
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.editing.image.DrawGeometry
import com.librestatic.lightforge.core.model.cameraFrame
import com.librestatic.lightforge.core.editing.image.PhotoAutoEnhancementSuggestions
import com.librestatic.lightforge.core.model.RawDevelopmentSettings
import com.librestatic.lightforge.core.model.RawMetadata
import com.librestatic.lightforge.core.model.RawOutputFormat
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.MediaEditorHistory
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutPrefs
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutStore
import com.librestatic.lightforge.core.designsystem.rememberMediaEditorLayoutChoices
import com.librestatic.lightforge.core.designsystem.EditorAdjustmentSlider
import com.librestatic.lightforge.core.designsystem.EditorAdjustmentSliderRules
import com.librestatic.lightforge.core.designsystem.MediaEditorShortcut
import com.librestatic.lightforge.core.designsystem.mediaEditorShortcuts
import com.librestatic.lightforge.feature.objecteraser.ObjectEraser
import com.librestatic.lightforge.feature.subjectclip.SubjectClipper
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.EditorSaveStage
import kotlin.math.abs
import kotlin.math.roundToInt

data class PhotoEditorContentState(
    val preview: Bitmap? = null,
    val originalPreview: Bitmap? = null,
    val cropSourcePreview: Bitmap? = null,
    /** True when [cropSourcePreview] shows the full sensor area instead of the camera framing. */
    val cropSourceFullSensor: Boolean = false,
    val isRendering: Boolean = false,
    val isExporting: Boolean = false,
    /** How far the running save has got; null until it reports. Only meaningful while [isExporting]. */
    val saveProgress: EditorSaveProgress? = null,
    /** The running save can go on without the editor; see [LocalPhotoSaveInBackground]. */
    val canSaveInBackground: Boolean = false,
    val isDirty: Boolean = false,
    val statusMessage: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedFilter: String = "none",
    val tone: EditOperation.Tone = EditOperation.Tone(),
    val colorOperations: List<EditOperation> = emptyList(),
    val autoEnhancementSuggestions: PhotoAutoEnhancementSuggestions? = null,
    val isAutoEnhancementAnalyzing: Boolean = false,
    val crop: EditOperation.Crop? = null,
    val straightenDegrees: Float = 0f,
    /** The recipe's pixel-moving operations ([photoGeometryOperations]); pending dabs follow them. */
    val geometry: List<EditOperation> = emptyList(),
    val isRaw: Boolean = false,
    val rawMetadata: RawMetadata? = null,
    val rawSettings: RawDevelopmentSettings = RawDevelopmentSettings(),
    val rawOutputFormat: RawOutputFormat = RawOutputFormat.JpegSrgb,
    /** Experimental object eraser result over [preview]; Save copy re-applies it at full size. */
    val erasePreview: Bitmap? = null,
    val eraseMethod: ObjectEraser.EraseMethod? = null,
    /** Experimental subject cut-out of [preview] around [subjectClipSeed]. */
    val subjectClipPreview: Bitmap? = null,
    val subjectClipSeed: PhotoPoint? = null,
    val subjectClipMethod: SubjectClipper.ClipMethod? = null,
    val isExperimentalProcessing: Boolean = false,
    /** The eraser's model is still loading: painting works, Apply waits for it. */
    val isEraserPreparing: Boolean = false,
    /** The photo with the whole colour grade applied by the GPU/CPU grader; wins over the legacy colour filter. */
    val gradedPreview: Bitmap? = null,
    val adjust: EditOperation.Adjust = EditOperation.Adjust(emptyMap()),
    val colorMix: EditOperation.ColorMix = EditOperation.ColorMix.Neutral,
    val look: EditOperation.Look? = null,
    /** Look thumbnails of the current photo keyed by look id (`builtin:vivid`, `custom:<uuid>`). */
    val lookThumbnails: Map<String, Bitmap> = emptyMap(),
    val customLooks: List<PhotoCustomLook> = emptyList(),
    /** The auto-straighten detector's answer in degrees, or null while unknown; clear it before each request. */
    val autoStraightenDegrees: Float? = null,
    /** The committed perspective correction, or null for none. */
    val perspective: EditOperation.Perspective? = null,
    /** The recipe's Draw layers, in paint order; the editor draws them over the graded preview. */
    val drawLayers: List<DrawLayer> = emptyList(),
)

@Composable
fun PhotoEditorContent(
    state: PhotoEditorContentState,
    onBack: () -> Unit,
    onSaveCopy: () -> Unit,
    onApply: (EditOperation) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onRawSettingsChange: (RawDevelopmentSettings) -> Unit = {},
    onRawSettingsChangeFinished: () -> Unit = {},
    onTonePreview: (EditOperation.Tone) -> Unit = { onApply(it) },
    onToneChangeFinished: () -> Unit = {},
    onApplyAutoSuggestion: (EditOperation.Tone?) -> Unit = { tone ->
        onApply(tone ?: EditOperation.Tone())
    },
    onRawOutputFormatChange: (RawOutputFormat) -> Unit = {},
    /** A crop drawn on the full sensor area that leaves the camera frame (null removes the crop). */
    onApplyFullSensorCrop: (EditOperation.Crop?, Float, EditOperation.Perspective?) -> Unit = { _, _, _ -> },
    /** The crop tool opened or closed; a RAW then develops the full sensor area as the crop source. */
    onCropToolActiveChange: (Boolean) -> Unit = {},
    onApplyObjectErase: (List<PhotoPoint>) -> Unit = {},
    onPrepareObjectEraser: () -> Unit = {},
    onClearObjectErase: () -> Unit = {},
    onPreviewSubjectClip: (PhotoPoint) -> Unit = {},
    onSaveSubjectClip: () -> Unit = {},
    onAdjustPreview: (EditOperation.Adjust) -> Unit = { onApply(it) },
    onAdjustChangeFinished: () -> Unit = {},
    onColorMixPreview: (EditOperation.ColorMix) -> Unit = { onApply(it) },
    onColorMixChangeFinished: () -> Unit = {},
    onLookPreview: (EditOperation.Look?) -> Unit = { look -> look?.let(onApply) },
    onLookChangeFinished: () -> Unit = {},
    onCreateCustomLook: () -> Unit = {},
    onRenameCustomLook: (id: String, name: String) -> Unit = { _, _ -> },
    onDeleteCustomLook: (id: String) -> Unit = {},
    onAutoStraighten: () -> Unit = {},
    /** Opens the host's image picker and reports the chosen picture back; null hides the Draw tab's image tool. */
    onPickDrawImage: (((PhotoDrawImage) -> Unit) -> Unit)? = null,
    /** Hands the photo to another editor app; the More tab only exists while this is set. */
    onOpenWith: (() -> Unit)? = null,
    /** Where the preview layout choices are remembered; null keeps them in the editor's own preferences. */
    layoutStore: MediaEditorLayoutStore? = null,
    modifier: Modifier = Modifier,
) {
    // Tool and uncommitted crop survive rotation; the edit history already lives in the view model.
    // Explicit keys: the host composes this under a navigation rail in landscape and a bottom bar
    // in portrait, so positional keys would not match across the rotation (F-E2E-05).
    val initialUi = LocalPhotoEditorInitialUi.current
    var cropDraft by rememberSaveable(stateSaver = PhotoCropDraftSaver, key = "photo-editor-crop-draft") {
        mutableStateOf<PhotoCropDraft?>(if (initialUi.tool == PhotoEditorTool.Crop) cropDraftFromState(state) else null)
    }
    var compareOriginal by remember { mutableStateOf(false) }
    val defaultTool = if (state.isRaw) PhotoEditorTool.Raw else PhotoEditorTool.Automatic
    var selectedTool by rememberSaveable(state.isRaw, key = "photo-editor-tool") {
        mutableStateOf(initialUi.tool ?: defaultTool)
    }
    var adjustTile by rememberSaveable(key = "photo-editor-adjust-tile") { mutableStateOf(initialUi.adjustTile) }
    var cropTool by rememberSaveable(key = "photo-editor-crop-tool") { mutableStateOf(initialUi.cropTool) }
    var looksTab by rememberSaveable(key = "photo-editor-looks-tab") { mutableStateOf(initialUi.looksTab) }
    var searchOpen by rememberSaveable(key = "photo-editor-search-open") { mutableStateOf(initialUi.searchOpen) }
    var visibility by rememberSaveable(key = "photo-editor-tools-visibility") { mutableStateOf(initialUi.visibility) }
    val nav = PhotoToolNav(adjustTile, cropTool, { cropTool = it }, looksTab, { looksTab = it })
    val panelActions = PhotoPanelActions(
        onAdjustPreview = onAdjustPreview,
        onAdjustChangeFinished = onAdjustChangeFinished,
        onColorMixPreview = onColorMixPreview,
        onColorMixChangeFinished = onColorMixChangeFinished,
        onLookPreview = onLookPreview,
        onLookChangeFinished = onLookChangeFinished,
        onCreateCustomLook = onCreateCustomLook,
        onRenameCustomLook = onRenameCustomLook,
        onDeleteCustomLook = onDeleteCustomLook,
        onAutoStraighten = onAutoStraighten,
        onOpenWith = onOpenWith,
    )
    // The Draw tab. Layers live in the host's history; the controller carries the tool, style and selection.
    val currentDrawLayers by rememberUpdatedState(state.drawLayers)
    val currentOnApply by rememberUpdatedState(onApply)
    val draw = remember {
        PhotoDrawController({ currentDrawLayers }, { layers -> currentOnApply(EditOperation.Draw(layers)) })
            .also { controller -> initialUi.drawTool?.let(controller::selectTool) }
    }
    val drawGeometry = remember(state.originalPreview, state.geometry) {
        state.originalPreview?.let { runCatching { DrawGeometry.forOperations(it.width, it.height, state.geometry) }.getOrNull() }
    }
    draw.frame = remember(drawGeometry) { drawGeometry?.let(::drawFrameOf) }
    draw.pickImage = onPickDrawImage
    // The recipe has caught up with a finished gesture: stop showing its in-flight copy.
    LaunchedEffect(state.drawLayers) { draw.cancelPreview() }
    // Brush dabs not yet applied; applied dabs live in the view model with the erased preview.
    var eraseStrokes by remember { mutableStateOf<List<PhotoPoint>>(emptyList()) }
    // Pending dabs are in edited-image coordinates: re-project them when crop/rotate/flip change.
    var eraseStrokesGeometry by remember { mutableStateOf(state.geometry) }
    if (eraseStrokesGeometry != state.geometry) {
        eraseStrokes = reprojectEditedPoints(eraseStrokes, eraseStrokesGeometry, state.geometry)
        eraseStrokesGeometry = state.geometry
    }
    val eraserSelected = selectedTool == PhotoEditorTool.ObjectEraser
    LaunchedEffect(eraserSelected) { if (eraserSelected) onPrepareObjectEraser() }
    // The dabs of the erase in flight, drawn over the blurred photo until it finishes.
    var appliedEraseStrokes by remember { mutableStateOf<List<PhotoPoint>>(emptyList()) }
    val experimental = ExperimentalToolActions(
        eraseStrokes = eraseStrokes,
        processingStrokes = appliedEraseStrokes,
        onEraseStrokesChange = { eraseStrokes = it },
        onApplyErase = {
            onApplyObjectErase(eraseStrokes)
            appliedEraseStrokes = eraseStrokes
            eraseStrokes = emptyList()
        },
        onClearErase = {
            eraseStrokes = emptyList()
            onClearObjectErase()
        },
        onPreviewSubjectClip = onPreviewSubjectClip,
        onSaveSubjectClip = onSaveSubjectClip,
    )
    // The camera frame inside the full sensor image; the crop tool draws it as the starting crop.
    val cameraFrame = state.rawMetadata?.takeIf { state.isRaw && state.rawSettings.cameraFraming }
        ?.cameraFrame(state.geometry)
    val fullSensorSource = cameraFrame != null && state.cropSourceFullSensor
    // Switch the draft's coordinates together with the crop source bitmap, in the same frame.
    cropDraft?.let { draft ->
        if (fullSensorSource && !draft.fullSensor) cropDraft = draft.toFullSensor(cameraFrame!!)
        else if (!fullSensorSource && draft.fullSensor) cropDraft = draft.toFramed(cameraFrame)
    }
    val cropToolOpen = selectedTool == PhotoEditorTool.Crop
    LaunchedEffect(cropToolOpen) { onCropToolActiveChange(cropToolOpen) }
    fun cropOutcomeOf(draft: PhotoCropDraft) = cropOutcome(draft, cameraFrame, state.crop)
    fun applyCropDraft(draft: PhotoCropDraft) {
        val outcome = cropOutcomeOf(draft)
        if (outcome.needsFullSensor) {
            onApplyFullSensorCrop(outcome.crop.takeUnless { it.isFullFrame }, outcome.straightenDegrees, outcome.perspective)
        } else outcome.operations.forEach(onApply)
    }
    fun commitCropDraft() {
        cropDraft?.let(::applyCropDraft)
        cropDraft = null
    }
    fun selectTool(tool: PhotoEditorTool) {
        if (tool == selectedTool) return
        commitCropDraft()
        selectedTool = tool
        if (tool == PhotoEditorTool.Crop) cropDraft = cropDraftFromState(state)
    }
    fun selectTab(tab: PhotoEditorTab) {
        searchOpen = false
        if (tab == selectedTool.tab()) {
            // The active tool shows and hides its own options.
            visibility = if (visibility == PhotoToolsVisibility.Open) PhotoToolsVisibility.ToolsOnly else PhotoToolsVisibility.Open
        } else {
            visibility = PhotoToolsVisibility.Open
            selectTool(tab.firstTool())
        }
    }
    fun navigateTo(destination: PhotoToolDestination) {
        destination.adjustTile?.let { adjustTile = it }
        destination.cropTool?.let { cropTool = it }
        destination.looksTab?.let { looksTab = it }
        destination.drawTool?.let(draw::selectTool)
        selectTool(destination.tool)
        visibility = PhotoToolsVisibility.Open
        searchOpen = false
    }
    // A changed crop draft is an edit: Back commits it (so Undo sees it) and then asks the host,
    // which shows its discard confirmation once the committed history reports dirty (V-04).
    var backAfterCropCommit by remember { mutableStateOf(false) }
    val currentOnBack by rememberUpdatedState(onBack)
    LaunchedEffect(backAfterCropCommit, state.isDirty) {
        if (backAfterCropCommit && state.isDirty) {
            backAfterCropCommit = false
            currentOnBack()
        }
    }
    fun backFromCropDraft() {
        val draft = cropDraft ?: return
        val outcome = cropOutcomeOf(draft)
        if (outcome.needsFullSensor || outcome.operations != cropEditOperations(cropDraftFromState(state))) {
            commitCropDraft()
            backAfterCropCommit = true
        } else cropDraft = null
        selectedTool = defaultTool
    }
    BackHandler(enabled = cropDraft != null, onBack = ::backFromCropDraft)
    // A save in flight is not cancelled by accident: Back and Esc only say to wait.
    var saveWaitHint by remember { mutableStateOf(false) }
    LaunchedEffect(state.isExporting) { if (!state.isExporting) saveWaitHint = false }
    BackHandler(enabled = state.isExporting) { saveWaitHint = true }
    BackHandler(enabled = searchOpen) { searchOpen = false }
    val context = LocalContext.current
    val layoutPrefs = layoutStore ?: remember(context) { MediaEditorLayoutPrefs(context, "photo_editor_layout") }
    // The shape of the edited photo, not of the crop draft's source: the draft changes neither
    // gradedPreview nor preview, so the choice of fit or fill holds while cropping.
    val mediaAspect = (state.gradedPreview ?: state.preview ?: state.originalPreview)
        ?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height }
    val layoutChoices = rememberMediaEditorLayoutChoices(layoutPrefs, mediaAspect)
    val toolsScroll = rememberScrollState()
    val freeMove = LocalPhotoFreeMove.current ?: remember { PhotoFreeMove(mutableStateOf(true)) }
    val canvas = rememberPhotoCanvasState(state.geometry, initial = initialUi.transform)
    // Turned off with the photo past the edges: bring it back inside.
    LaunchedEffect(freeMove.enabled) { if (!freeMove.enabled) canvas.bringInside() }
    val fade = remember { PhotoChromeFade(forced = initialUi.seeThrough) }
    val title = stringResource(R.string.photo_editor_title)
    PhotoEditorBody(
        // Ctrl+Z / Ctrl+Shift+Z walk the history and Esc leaves the crop draft or the editor.
        modifier = modifier.fillMaxSize().semantics { paneTitle = title }.mediaEditorShortcuts { command ->
            when (command) {
                MediaEditorShortcut.Undo -> (state.canUndo && !state.isExperimentalProcessing).also { if (it) onUndo() }
                MediaEditorShortcut.Redo -> (state.canRedo && !state.isExperimentalProcessing).also { if (it) onRedo() }
                MediaEditorShortcut.Cancel -> {
                    if (state.isExporting) saveWaitHint = true
                    else if (cropDraft != null) backFromCropDraft() else onBack()
                    true
                }
                else -> false
            }
        },
        // What the canvas shows: the crop tool works on its own source, uncropped.
        photoAspect = (state.cropSourcePreview?.takeIf { cropDraft != null } ?: state.gradedPreview ?: state.preview ?: state.originalPreview)
            ?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height },
        // Every crop handle must be reachable, so there the photo stays clear of the controls.
        keepClear = cropDraft != null,
        visibility = visibility,
        onShowTools = { visibility = PhotoToolsVisibility.Open },
        fade = fade,
        onStageTouch = { searchOpen = false },
        topRow = { rowModifier ->
            PhotoEditorTopRow(
                onCancel = { if (cropDraft != null) backFromCropDraft() else onBack() },
                onSave = {
                    commitCropDraft()
                    onSaveCopy()
                },
                // Nothing to copy until the photo itself has been read.
                saveEnabled = state.preview != null && !state.isExporting && !state.isExperimentalProcessing,
                history = MediaEditorHistory(
                    canUndo = state.canUndo && !state.isExperimentalProcessing,
                    canRedo = state.canRedo && !state.isExperimentalProcessing,
                    onUndo = onUndo,
                    onRedo = onRedo,
                    undoLabel = stringResource(R.string.photo_editor_undo),
                    redoLabel = stringResource(R.string.photo_editor_redo),
                ),
                modifier = rowModifier,
            )
        },
        zoomControls = { zoomModifier ->
            // With the tools hidden they only show while there is a zoom to undo.
            val wanted = visibility != PhotoToolsVisibility.Hidden || !canvas.isAtRest
            if (cropDraft == null && !state.isExperimentalProcessing && mediaAspect != null && wanted) {
                PhotoZoomControls(
                    canvas,
                    canFill = canvas.layout.coverScale >= FillMinCoverScale,
                    onMode = { fill ->
                        layoutChoices.setFill(fill)
                        canvas.show(fill)
                    },
                    modifier = zoomModifier,
                )
            }
        },
        notice = { noticeModifier -> StageNotice(state, selectedTool, cropDraft == null, noticeModifier) },
        stage = { window, viewport ->
            PreviewStage(
                state, cropDraft, cameraFrame, compareOriginal, { compareOriginal = it }, { cropDraft = it }, selectedTool, cropTool,
                experimental, draw, drawGeometry, canvas, window, viewport,
                fill = layoutChoices.fill,
                freeMove = freeMove.enabled,
            )
        },
        tools = PhotoToolBarActions(
            tabs = photoEditorTabs(state.isRaw, canOpenWith = onOpenWith != null),
            selected = selectedTool.tab(),
            searchOpen = searchOpen,
            visibility = visibility,
            onSelect = ::selectTab,
            onSearch = { searchOpen = !searchOpen },
            onFold = {
                searchOpen = false
                visibility = visibility.folded()
            },
        ),
        options = { optionsModifier, sideBySide ->
            if (searchOpen) {
                val entries = remember(state.isRaw, onOpenWith != null) { photoToolEntries(state.isRaw, onOpenWith != null) }
                PhotoToolSearchPanel(entries, onSelect = ::navigateTo, modifier = optionsModifier)
            } else {
                PhotoTools(
                    state,
                    selectedTool,
                    ::selectTool,
                    nav,
                    panelActions,
                    cropDraft,
                    { cropDraft = it },
                    cameraFrame,
                    ::applyCropDraft,
                    onApply,
                    onRawSettingsChange,
                    onRawSettingsChangeFinished,
                    onApplyAutoSuggestion,
                    onRawOutputFormatChange,
                    experimental,
                    draw,
                    freeMove = freeMove,
                    // An erase or cut-out in flight owns the photo: the panel waits for it.
                    modifier = optionsModifier.blockInputWhile(state.isExperimentalProcessing),
                    // Beside the photo the panel is narrow: cards share its width instead of scrolling sideways.
                    wrapCards = sideBySide,
                    scrollState = toolsScroll,
                )
            }
        },
    ) {
        if (state.isExporting) {
            PhotoSaveProgressOverlay(
                progress = state.saveProgress ?: EditorSaveProgress(EditorSaveStage.Preparing),
                showWaitHint = saveWaitHint,
                onContinueInBackground = LocalPhotoSaveInBackground.current.takeIf { state.canSaveInBackground },
            )
        }
    }
}

@Composable
private fun PreviewStage(
    state: PhotoEditorContentState,
    cropDraft: PhotoCropDraft?,
    cameraFrame: EditOperation.Crop?,
    compareOriginal: Boolean,
    onCompareOriginalChange: (Boolean) -> Unit,
    onCropDraftChange: (PhotoCropDraft) -> Unit,
    selectedTool: PhotoEditorTool,
    cropTool: PhotoCropTool,
    experimental: ExperimentalToolActions,
    draw: PhotoDrawController,
    drawGeometry: DrawGeometry?,
    canvas: PhotoCanvasState,
    window: Size,
    viewport: Rect,
    fill: Boolean,
    freeMove: Boolean,
) {
    // The crop handles live in unzoomed viewport space, so cropping always works at 1x.
    val zoomEnabled = cropDraft == null
    Box(
        Modifier
            .fillMaxSize()
            .testTag("photo-editor-preview")
            .clipToBounds()
            .blockInputWhile(state.isExperimentalProcessing)
            .photoCanvasGestures(
                canvas,
                enabled = zoomEnabled,
                // One finger draws and erases, so only two fingers move the photo there.
                singleFingerPan = selectedTool != PhotoEditorTool.ObjectEraser && selectedTool != PhotoEditorTool.Draw,
                doubleTapZoom = selectedTool != PhotoEditorTool.ObjectEraser &&
                    selectedTool != PhotoEditorTool.SubjectClip && selectedTool != PhotoEditorTool.Draw,
                free = freeMove,
            ),
    ) {
        val erasing = selectedTool == PhotoEditorTool.ObjectEraser && cropDraft == null
        val clipping = selectedTool == PhotoEditorTool.SubjectClip && cropDraft == null
        val drawing = selectedTool == PhotoEditorTool.Draw && cropDraft == null
        val generating = erasing && state.isExperimentalProcessing
        // Blur the photo while the eraser works so the marked shape stands out (no-op before Android 12).
        val blur by animateDpAsState(if (generating) 12.dp else 0.dp, label = "erase-blur")
        val preview = when {
            cropDraft != null -> state.cropSourcePreview ?: state.originalPreview ?: state.preview
            compareOriginal -> state.originalPreview ?: state.preview
            clipping && state.subjectClipPreview != null -> state.subjectClipPreview
            else -> state.gradedPreview ?: state.erasePreview ?: state.preview
        }
        // Draw layers go over the graded photo with the exporter's own rasterizer, so the preview matches the file.
        val shown = rememberDrawnPreview(preview, draw.layers, drawGeometry, enabled = cropDraft == null && !compareOriginal && !clipping)
        val viewportSize = IntSize(viewport.width.roundToInt(), viewport.height.roundToInt())
        val photoSize = preview?.let { IntSize(it.width, it.height) } ?: IntSize.Zero
        // Before anything below reads it, so the first frame is already in place.
        canvas.update(CanvasLayout(window, viewport, fittedImageBounds(viewportSize, photoSize).size), fill = fill, lock = !zoomEnabled)
        val inViewport = Modifier.placedAt(viewport)
        if (preview != null) {
            val description = stringResource(R.string.photo_editor_preview_description)
            Box(inViewport.photoCanvasLayer(canvas)) {
            Image(
                bitmap = (shown ?: preview).asImageBitmap(),
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(rotationZ = cropDraft?.straightenDegrees ?: 0f)
                    .then(if (blur > 0.dp) Modifier.blur(blur) else Modifier)
                    .pointerInput(state.originalPreview, cropDraft, erasing, clipping, drawing) {
                    if (cropDraft != null || state.originalPreview == null || erasing || clipping || drawing) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onCompareOriginalChange(true)
                        var comparing = true
                        try {
                            do {
                                val event = awaitPointerEvent()
                                // A pinch or pan is not a compare press: end it, then wait for release.
                                if (comparing && (event.changes.any { it.isConsumed } ||
                                        event.changes.count { it.pressed } >= 2)
                                ) {
                                    comparing = false
                                    onCompareOriginalChange(false)
                                }
                            } while (event.changes.any { it.pressed })
                        } finally {
                            onCompareOriginalChange(false)
                        }
                        down.consume()
                    }
                },
            )
            cropDraft?.let {
                if (cropTool == PhotoCropTool.Perspective) {
                    PhotoPerspectiveOverlay(
                        bitmap = preview,
                        corners = it.perspective,
                        onChange = { corners -> onCropDraftChange(it.withPerspective(corners)) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    InteractiveCropOverlay(
                        bitmapSize = IntSize(preview.width, preview.height),
                        draft = it,
                        onChange = onCropDraftChange,
                        modifier = Modifier.fillMaxSize(),
                        referenceFrame = cameraFrame?.takeIf { _ -> it.fullSensor }?.toDraft(),
                    )
                    if (it.hasPerspective) {
                        PerspectiveQuadOutline(IntSize(preview.width, preview.height), it.perspective, Modifier.fillMaxSize())
                    }
                }
            }
            if (drawing) {
                PhotoDrawOverlay(draw, IntSize(preview.width, preview.height), Modifier.fillMaxSize())
            }
            if (erasing || clipping) {
                ExperimentalPreviewOverlay(
                    bitmapSize = IntSize(preview.width, preview.height),
                    erasing = erasing,
                    eraseStrokes = if (generating) experimental.processingStrokes else experimental.eraseStrokes,
                    onEraseStrokesChange = experimental.onEraseStrokesChange,
                    subjectClipSeed = state.subjectClipSeed,
                    onSubjectTap = experimental.onPreviewSubjectClip,
                    modifier = Modifier.fillMaxSize(),
                    processing = generating,
                )
            }
            }
            if (state.isExperimentalProcessing && !generating) {
                Box(inViewport, contentAlignment = Alignment.Center) { GalleryLoadingIndicator() }
            }
        } else {
            Box(inViewport, contentAlignment = Alignment.Center) {
                val placeholder = LocalPhotoEditorPlaceholder.current
                if (state.isRendering && placeholder != null) {
                    // The picture that was on screen stays until the editor's own preview is ready.
                    var slow by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        delay(SlowPreviewAfterMillis)
                        slow = true
                    }
                    Image(placeholder, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    if (slow) GalleryLoadingIndicator(color = PhotoChromeTokens.OnBackdrop)
                } else if (state.isRendering) {
                    GalleryLoadingIndicator(color = PhotoChromeTokens.OnBackdrop)
                } else if (state.statusMessage == null) {
                    // A failed load also posts a status message; one notice is enough.
                    Text(
                        stringResource(R.string.photo_editor_preview_unavailable),
                        color = PhotoChromeTokens.OnBackdrop,
                    )
                }
            }
        }
        StatusBarScrim(canvas)
    }
}

/** The picture the person was looking at, shown while the editor's own preview is being made. */
val LocalPhotoEditorPlaceholder = staticCompositionLocalOf<ImageBitmap?> { null }

private const val SlowPreviewAfterMillis = 300L

/** Lays this element out in [viewport], in pixels of its parent. */
private fun Modifier.placedAt(viewport: Rect): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints.fixed(viewport.width.roundToInt().coerceAtLeast(0), viewport.height.roundToInt().coerceAtLeast(0)),
    )
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(viewport.left.roundToInt(), viewport.top.roundToInt()) }
}

/** What the editor has to say about the photo right now, over the canvas and clear of the tools. */
@Composable
private fun StageNotice(state: PhotoEditorContentState, tool: PhotoEditorTool, notCropping: Boolean, modifier: Modifier) {
    val erasing = tool == PhotoEditorTool.ObjectEraser && notCropping
    val message = state.statusMessage
    when {
        erasing && state.isExperimentalProcessing && state.preview != null ->
            EraseProgressHint(stringResource(R.string.photo_editor_eraser_generating), modifier)
        message != null -> Surface(
            // Drawn over the photo, so it carries its own container instead of bare text.
            modifier = modifier,
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        ) {
            Text(
                message,
                Modifier.padding(horizontal = GallerySpacing.Md, vertical = GallerySpacing.Sm),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        erasing && state.isEraserPreparing && state.preview != null ->
            EraseProgressHint(stringResource(R.string.photo_editor_eraser_preparing), modifier)
    }
}

/** The eraser's busy pill: drawn over the photo, so it carries its own container like the status message. */
@Composable
private fun EraseProgressHint(text: String, modifier: Modifier) {
    Surface(
        modifier = modifier.testTag("photo-editor-eraser-progress"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Row(
            Modifier.padding(start = GallerySpacing.Sm, end = GallerySpacing.Md, top = GallerySpacing.Xs, bottom = GallerySpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            GalleryLoadingIndicator(Modifier.size(36.dp), color = MaterialTheme.colorScheme.inversePrimary)
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Swallows every touch on this element and its children while [blocked]. */
private fun Modifier.blockInputWhile(blocked: Boolean): Modifier =
    if (!blocked) this else pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

@Composable
private fun PhotoTools(
    state: PhotoEditorContentState,
    selectedTool: PhotoEditorTool,
    onSelectTool: (PhotoEditorTool) -> Unit,
    nav: PhotoToolNav,
    actions: PhotoPanelActions,
    cropDraft: PhotoCropDraft?,
    onCropDraftChange: (PhotoCropDraft?) -> Unit,
    cameraFrame: EditOperation.Crop?,
    onApplyCrop: (PhotoCropDraft) -> Unit,
    onApply: (EditOperation) -> Unit,
    onRawSettingsChange: (RawDevelopmentSettings) -> Unit,
    onRawSettingsChangeFinished: () -> Unit,
    onApplyAutoSuggestion: (EditOperation.Tone?) -> Unit,
    onRawOutputFormatChange: (RawOutputFormat) -> Unit,
    experimental: ExperimentalToolActions,
    draw: PhotoDrawController,
    freeMove: PhotoFreeMove,
    modifier: Modifier,
    wrapCards: Boolean,
    scrollState: ScrollState,
) {
    Column(
        modifier.padding(vertical = GallerySpacing.Md),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.Lg)) {
            Text(tabLabel(selectedTool.tab()), style = MaterialTheme.typography.titleMedium)
        }
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(scrollState)
                .padding(horizontal = GallerySpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
        ) {
            when (selectedTool) {
                PhotoEditorTool.Automatic -> AutomaticControls(state, onApplyAutoSuggestion, wrap = wrapCards)
                PhotoEditorTool.Crop -> cropDraft?.let { draft ->
                    CropControls(
                        draft = draft,
                        cropTool = nav.cropTool,
                        onCropToolChange = nav.onCropTool,
                        sourceAspectRatio = (state.cropSourcePreview ?: state.preview)
                            ?.let { it.width.toFloat() / it.height } ?: 1f,
                        autoStraightenDegrees = state.autoStraightenDegrees,
                        onAutoStraighten = actions.onAutoStraighten,
                        onChange = { onCropDraftChange(it) },
                        // The overlay frames the rotated image, so the draft turns with it.
                        onRotate = { clockwise ->
                            var turned = draft
                            repeat(if (clockwise) 1 else 3) { turned = turned.rotatedClockwise() }
                            onCropDraftChange(turned)
                            onApply(EditOperation.Rotate(if (clockwise) 90 else 270))
                        },
                        onFlip = { horizontal ->
                            onCropDraftChange(if (horizontal) draft.flippedHorizontally() else draft.flippedVertically())
                            onApply(EditOperation.Flip(horizontal = horizontal))
                        },
                        onCameraFraming = cameraFrame?.takeIf { draft.fullSensor }?.let { frame ->
                            { onCropDraftChange(draft.resetToFrame(frame)) }
                        },
                    )
                }
                PhotoEditorTool.Adjust -> AdjustControls(state, nav.adjustTile, actions)
                PhotoEditorTool.Filters -> FiltersControls(state, nav.looksTab, nav.onLooksTab, actions, wrap = wrapCards)
                PhotoEditorTool.ObjectEraser -> {
                    ActionsTools(selectedTool, onSelectTool)
                    ObjectEraserControls(state, experimental)
                }
                PhotoEditorTool.SubjectClip -> {
                    ActionsTools(selectedTool, onSelectTool)
                    SubjectClipControls(state, experimental)
                }
                PhotoEditorTool.Draw -> PhotoDrawControls(draw)
                PhotoEditorTool.More -> MoreControls(actions.onOpenWith, freeMove)
                PhotoEditorTool.Raw -> RawControls(
                    state.rawSettings,
                    state.rawMetadata,
                    onRawSettingsChange,
                    onRawSettingsChangeFinished,
                )
                PhotoEditorTool.Export -> RawExportControls(state.rawOutputFormat, onRawOutputFormatChange)
            }
            // Said where people land and save from; the working tools keep the room for their controls.
            if (selectedTool in CopyPolicyTools) {
                Text(
                    stringResource(R.string.photo_editor_copy_policy),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // Outside the scrolling panel so Apply/Clear, Save cut-out and crop Apply stay on screen (Z-03).
        if (selectedTool in PinnedActionTools) Box(Modifier.padding(horizontal = GallerySpacing.Lg)) {
            when (selectedTool) {
                PhotoEditorTool.ObjectEraser -> ObjectEraserActions(state, experimental)
                PhotoEditorTool.SubjectClip -> SubjectClipActions(state, experimental)
                PhotoEditorTool.Crop -> cropDraft?.let { draft ->
                    val leaveCrop = { onSelectTool(if (state.isRaw) PhotoEditorTool.Raw else PhotoEditorTool.Automatic) }
                    CropActions(
                        draft = draft,
                        onChange = { onCropDraftChange(it) },
                        onCancel = {
                            onCropDraftChange(null)
                            leaveCrop()
                        },
                        onApply = {
                            onApplyCrop(draft)
                            onCropDraftChange(null)
                            leaveCrop()
                        },
                    )
                }
                else -> Unit
            }
        }

    }
}

private val CopyPolicyTools = setOf(PhotoEditorTool.Automatic, PhotoEditorTool.More, PhotoEditorTool.Raw, PhotoEditorTool.Export)
private val PinnedActionTools = setOf(PhotoEditorTool.ObjectEraser, PhotoEditorTool.SubjectClip, PhotoEditorTool.Crop)

@Composable
private fun AutomaticControls(
    state: PhotoEditorContentState,
    onApply: (EditOperation.Tone?) -> Unit,
    wrap: Boolean,
) {
    val source = state.originalPreview ?: state.preview
    if (source == null) {
        if (state.isAutoEnhancementAnalyzing || state.isRendering) GalleryLoadingIndicator()
        return
    }
    val suggestions = state.autoEnhancementSuggestions
    val cards: List<@Composable (Modifier) -> Unit> = listOf(
        { cardModifier ->
            AutoSuggestionCard(
                tag = "photo-editor-auto-original",
                source = source,
                label = stringResource(R.string.photo_editor_filter_original),
                tone = null,
                selected = state.tone == EditOperation.Tone() && state.selectedFilter == "none",
                enabled = true,
                onClick = { onApply(null) },
                modifier = cardModifier,
            )
        },
        { cardModifier ->
            AutoSuggestionCard(
                tag = "photo-editor-auto-enhance",
                source = source,
                label = stringResource(R.string.photo_editor_auto_enhance),
                tone = suggestions?.enhance,
                selected = suggestions?.enhance == state.tone && state.selectedFilter == "none",
                enabled = suggestions != null,
                onClick = { suggestions?.enhance?.let(onApply) },
                modifier = cardModifier,
            )
        },
        { cardModifier ->
            AutoSuggestionCard(
                tag = "photo-editor-auto-dynamic",
                source = source,
                label = stringResource(R.string.photo_editor_auto_dynamic),
                tone = suggestions?.dynamic,
                selected = suggestions?.dynamic == state.tone && state.selectedFilter == "none",
                enabled = suggestions != null,
                onClick = { suggestions?.dynamic?.let(onApply) },
                modifier = cardModifier,
            )
        },
    )
    if (wrap) {
        // Beside the media the cards share the inspector width, or stack when it is too narrow for a row,
        // instead of scrolling off its edge.
        PhotoCardGrid(cards.size, minCellWidth = 84.dp, singleRowOrStack = true) { index, cardModifier -> cards[index](cardModifier) }
    } else {
        val rowState = rememberLazyListState()
        LazyRow(Modifier.sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
            items(cards) { it(Modifier.width(120.dp)) }
        }
    }
    if (state.isAutoEnhancementAnalyzing) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
            GalleryLoadingIndicator()
            Text(stringResource(R.string.photo_editor_auto_analyzing), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AutoSuggestionCard(
    tag: String,
    source: Bitmap,
    label: String,
    tone: EditOperation.Tone?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val matrix = remember(tone) {
        tone?.let { ColorFilter.colorMatrix(ColorMatrix(
            com.librestatic.lightforge.core.editing.image.PhotoColorTransform.combinedValues(listOf(it)),
        )) }
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier.testTag(tag),
    ) {
        Column {
            Image(
                bitmap = source.asImageBitmap(),
                contentDescription = stringResource(R.string.photo_editor_auto_preview, label),
                contentScale = ContentScale.Crop,
                colorFilter = matrix,
                modifier = Modifier.fillMaxWidth().height(64.dp),
            )
            Text(
                label,
                Modifier.padding(GallerySpacing.Sm),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RawControls(
    settings: RawDevelopmentSettings,
    metadata: RawMetadata?,
    onChange: (RawDevelopmentSettings) -> Unit,
    onChangeFinished: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = {
            // Framing is a choice about the frame, not an adjustment, so reset keeps it.
            onChange(RawDevelopmentSettings(cameraFraming = settings.cameraFraming))
            onChangeFinished()
        }) {
            Text(stringResource(R.string.photo_editor_reset_raw))
        }
    }
    metadata?.let {
        Text(
            stringResource(
                R.string.photo_editor_raw_metadata,
                listOf(it.make, it.model).filter(String::isNotBlank).joinToString(" "),
                it.dimensions(settings.cameraFraming).width,
                it.dimensions(settings.cameraFraming).height,
                it.bitsPerSample,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (it.hasMeaningfulCameraCrop) {
            RawFramingChoice(settings, it, onChange, onChangeFinished)
        }
    }
    RawSlider(stringResource(R.string.photo_editor_exposure), settings.exposureEv, -5f..5f, onChangeFinished) {
        onChange(settings.copy(exposureEv = it))
    }
    RawSlider(stringResource(R.string.photo_editor_temperature), settings.temperatureKelvin.toFloat(), 2_000f..14_000f, onChangeFinished) {
        onChange(settings.copy(temperatureKelvin = it.toInt()))
    }
    RawSlider(stringResource(R.string.photo_editor_tint), settings.tint, -150f..150f, onChangeFinished) { onChange(settings.copy(tint = it)) }
    RawSlider(stringResource(R.string.photo_editor_highlights), settings.highlights, -1f..1f, onChangeFinished) { onChange(settings.copy(highlights = it)) }
    RawSlider(stringResource(R.string.photo_editor_shadows), settings.shadows, -1f..1f, onChangeFinished) { onChange(settings.copy(shadows = it)) }
    RawSlider(stringResource(R.string.photo_editor_whites), settings.whites, -1f..1f, onChangeFinished) { onChange(settings.copy(whites = it)) }
    RawSlider(stringResource(R.string.photo_editor_blacks), settings.blacks, -1f..1f, onChangeFinished) { onChange(settings.copy(blacks = it)) }
    RawSlider(stringResource(R.string.photo_editor_contrast), settings.contrast, -1f..1f, onChangeFinished) { onChange(settings.copy(contrast = it)) }
    RawSlider(stringResource(R.string.photo_editor_saturation), settings.saturation, -1f..1f, onChangeFinished) { onChange(settings.copy(saturation = it)) }
    RawSlider(stringResource(R.string.photo_editor_vibrance), settings.vibrance, -1f..1f, onChangeFinished) { onChange(settings.copy(vibrance = it)) }
    RawSlider(stringResource(R.string.photo_editor_highlight_recovery), settings.highlightRecovery, 0f..1f, onChangeFinished) {
        onChange(settings.copy(highlightRecovery = it))
    }
    RawSlider(stringResource(R.string.photo_editor_noise_reduction), settings.luminanceNoiseReduction, 0f..1f, onChangeFinished) {
        onChange(settings.copy(luminanceNoiseReduction = it))
    }
    RawSlider(stringResource(R.string.photo_editor_chroma_noise_reduction), settings.chromaNoiseReduction, 0f..1f, onChangeFinished) {
        onChange(settings.copy(chromaNoiseReduction = it))
    }
    RawSlider(stringResource(R.string.photo_editor_sharpening), settings.sharpening, 0f..1f, onChangeFinished) {
        onChange(settings.copy(sharpening = it))
    }
}

@Composable
private fun RawFramingChoice(
    settings: RawDevelopmentSettings,
    metadata: RawMetadata,
    onChange: (RawDevelopmentSettings) -> Unit,
    onChangeFinished: () -> Unit,
) {
    val options = listOf(true to R.string.photo_editor_raw_camera_framing, false to R.string.photo_editor_raw_full_sensor)
    Column(
        Modifier.fillMaxWidth().testTag("raw-camera-framing"),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (framing, label) ->
                SegmentedButton(
                    selected = settings.cameraFraming == framing,
                    onClick = {
                        if (settings.cameraFraming != framing) {
                            onChange(settings.copy(cameraFraming = framing))
                            onChangeFinished()
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    modifier = Modifier.testTag(if (framing) "raw-framing-camera" else "raw-framing-full"),
                ) {
                    Text(stringResource(label))
                }
            }
        }
        Text(
            stringResource(
                R.string.photo_editor_raw_framing_summary,
                metadata.width, metadata.height, metadata.fullWidth, metadata.fullHeight,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RawSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onFinished: () -> Unit,
    onChange: (Float) -> Unit,
) {
    val wholeNumbers = range.endInclusive > 100f
    if (range.start < 0f && range.endInclusive > 0f) {
        // Bidirectional (exposure, tint, highlights…): centred fill and a detent at 0.
        EditorAdjustmentSlider(
            label = label,
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            displayValue = { EditorAdjustmentSliderRules.format(it, 0f, decimals = if (wholeNumbers) 0 else 2) },
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(if (wholeNumbers) value.toInt().toString() else "%.2f".format(value), style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun RawExportControls(selected: RawOutputFormat, onSelected: (RawOutputFormat) -> Unit) {
    Text(stringResource(R.string.photo_editor_output_format), style = MaterialTheme.typography.titleSmall)
    // Capability-gate TIFF until its 16-bit post-processing path can reproduce every preview
    // operation; JPEG currently has verified preview/export parity.
    FilterChip(
        selected = selected == RawOutputFormat.JpegSrgb,
        onClick = { onSelected(RawOutputFormat.JpegSrgb) },
        label = { Text(stringResource(R.string.photo_editor_output_jpeg)) },
    )
}

/** The smallest cover scale worth a fill toggle: below it the photo already fills its stage. */
private const val FillMinCoverScale = 1.02f
