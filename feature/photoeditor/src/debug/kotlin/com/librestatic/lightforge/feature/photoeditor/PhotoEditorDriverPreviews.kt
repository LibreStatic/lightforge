package com.librestatic.lightforge.feature.photoeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.InMemoryMediaEditorLayoutStore
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutStore
import com.librestatic.lightforge.core.designsystem.mediaAspectBucket
import com.librestatic.lightforge.core.ml.ModelDownloadWait
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.EditorSaveStage
import com.librestatic.lightforge.core.model.RawCameraCrop
import com.librestatic.lightforge.core.model.RawDevelopmentSettings
import com.librestatic.lightforge.core.model.RawMetadata
import com.librestatic.lightforge.core.model.AdjustKey
import com.librestatic.lightforge.core.model.ColorMixBand
import com.librestatic.lightforge.core.model.ColorMixHue
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.feature.objecteraser.InpaintModelCatalog
import com.librestatic.lightforge.feature.objecteraser.InpaintModelStatus

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// Each one feeds fake state into the real production composable; callbacks are no-ops.

/** Editor with a loaded photo and undo history. Driver: `PhotoEditorDriverPreviewsKt.PhotoEditorPreview`. */
@Preview
@Composable
fun PhotoEditorPreview() = DriverFrame {
    val photo = remember { fakePhoto() }
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(preview = photo, originalPreview = photo, isDirty = true, canUndo = true),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
    )
}

/** Editor while the first preview is still decoding. */
@Preview
@Composable
fun PhotoEditorLoadingPreview() = DriverFrame {
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(isRendering = true),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
    )
}

/** RAW editor whose file declares a 4.6x digital zoom: the camera framing / full sensor choice is shown. */
@Preview
@Composable
fun RawCameraFramingPreview() = DriverFrame {
    RawEditorPreview(RawCameraCrop(left = 1_564, top = 1_173, width = 873, height = 654))
}

/** RAW editor with only the 8 px margins plain DNG writers declare: no framing choice is offered. */
@Preview
@Composable
fun RawSmallMarginPreview() = DriverFrame {
    RawEditorPreview(RawCameraCrop(left = 8, top = 8, width = 3_984, height = 2_984))
}

/**
 * RAW editor whose file declares a camera frame (3600x2700 at 200,150 of a 4000x3000 sensor), with the
 * full-sensor crop source already published. Open the Crop tool (`click tag=photo-editor-tool-crop`) to see
 * the whole image with the camera frame as the crop rectangle.
 */
@Preview
@Composable
fun RawCropToolFullSensorPreview() = DriverFrame {
    val photo = remember { fakePhoto() }
    val crop = RawCameraCrop(left = 200, top = 150, width = 3_600, height = 2_700)
    val metadata = remember {
        RawMetadata(
            make = "OpenCineCam", model = "Sensor", width = crop.width, height = crop.height,
            bitsPerSample = 12, blackLevel = 64, whiteLevel = 4_095,
            fullWidth = 4_000, fullHeight = 3_000, cameraCrop = crop,
        )
    }
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(
            preview = photo, originalPreview = photo, cropSourcePreview = fakePhoto(), cropSourceFullSensor = true,
            isRaw = true, rawMetadata = metadata,
        ),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
    )
}

/** A layout store that forgets everything, so previews never read the device's saved choices. */
@Composable
private fun driverLayoutStore(
    fill: Boolean? = null,
    aspect: Float? = null,
): MediaEditorLayoutStore = remember {
    InMemoryMediaEditorLayoutStore().also { store ->
        fill?.let { store.saveFill(mediaAspectBucket(aspect), it) }
    }
}

/** A portrait photo: on a phone the controls float over its lower part. */
@Preview
@Composable
fun PhotoEditorPortraitPreview() = ShapedEditor(900, 1200)

/** Landscape photo with the preview filling the whole screen (cover-cropped). */
@Preview
@Composable
fun PhotoEditorFillPreview() = DriverFrame {
    val photo = remember { fakePhoto() }
    PhotoEditorContent(
        state = PhotoEditorContentState(preview = photo, originalPreview = photo, isDirty = true, canUndo = true),
        layoutStore = driverLayoutStore(fill = true, aspect = 1200f / 900f),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
    )
}

/** A 16:9 photo: in a narrow window it hugs the top and the controls get the rest. */
@Preview
@Composable
fun PhotoEditorWidePreview() = ShapedEditor(1600, 900)

/** A 3:1 panorama. */
@Preview
@Composable
fun PhotoEditorPanoramaPreview() = ShapedEditor(1800, 600)

@Preview
@Composable
fun PhotoEditorSquarePreview() = ShapedEditor(1000, 1000)

@Preview
@Composable
fun PhotoEditorTallPreview() = ShapedEditor(900, 1600)

/** A 16:9 photo already cropped to a square: the crop tool shows all of it. */
@Preview
@Composable
fun PhotoEditorWideCroppedPreview() = ShapedEditor(900, 900, sourceWidth = 1600)

/** A 16:9 photo already cropped to a panorama: the crop tool needs more height than the crop. */
@Preview
@Composable
fun PhotoEditorPanoramaCroppedPreview() = ShapedEditor(1600, 533, sourceHeight = 900)

/** Every tool can be opened from here: the crop tool has its source photo too. */
@Composable
private fun ShapedEditor(
    width: Int,
    height: Int,
    sourceWidth: Int = width,
    sourceHeight: Int = height,
) = DriverFrame {
    val photo = remember { measuredPhoto(width, height) }
    val source = remember { measuredPhoto(sourceWidth, sourceHeight) }
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(preview = photo, originalPreview = photo, cropSourcePreview = source, isDirty = true, canUndo = true),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
        onOpenWith = {},
    )
}

/** A gradient with a frame on its very edge and its diagonals, so a cut or an empty band is easy to see. */
private fun measuredPhoto(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
    val w = width.toFloat()
    val h = height.toFloat()
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, w, h, Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF1E3A5F.toInt(), 0xFFE07A5F.toInt(), 0xFFF2CC8F.toInt()), null, Shader.TileMode.CLAMP)
    })
    val line = Paint().apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 12f }
    canvas.drawRect(6f, 6f, w - 6f, h - 6f, line)
    line.strokeWidth = 3f
    canvas.drawLine(0f, 0f, w, h, line)
    canvas.drawLine(w, 0f, 0f, h, line)
}

@Composable
private fun RawEditorPreview(crop: RawCameraCrop) {
    val photo = remember { fakePhoto() }
    val metadata = remember {
        RawMetadata(
            make = "OpenCineCam", model = "Sensor", width = crop.width, height = crop.height,
            bitsPerSample = 12, blackLevel = 64, whiteLevel = 4_095,
            fullWidth = 4_000, fullHeight = 3_000, cameraCrop = crop,
        )
    }
    var settings by remember { mutableStateOf(RawDevelopmentSettings()) }
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(
            preview = photo, originalPreview = photo, isRaw = true, rawMetadata = metadata, rawSettings = settings,
        ),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
        onRawSettingsChange = { settings = it },
    )
}

/**
 * Every eraser model download state, stacked: offer, failed, queued, paused on Wi-Fi, downloading
 * and installed. Its buttons talk to WorkManager, which the headless driver does not initialize.
 */
@Preview(heightDp = 1400)
@Composable
fun EraserModelPanelStatesPreview() = DriverFrame {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(GallerySpacing.Md),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
    ) {
        listOf(
            InpaintModelStatus.NotInstalled,
            InpaintModelStatus.Failed,
            InpaintModelStatus.Queued(wait = null),
            InpaintModelStatus.Queued(wait = ModelDownloadWait.WiFi),
            InpaintModelStatus.Downloading(bytes = 9_400_000, total = 27_800_000),
            InpaintModelStatus.Installed,
        ).forEach { EraserModelPanel(it) }
    }
}

/** The generative eraser's model panel in each state, which sits below the MI-GAN panel in the eraser controls. */
@Preview(heightDp = 1500)
@Composable
fun GenerativeEraserModelPanelStatesPreview() = DriverFrame {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(GallerySpacing.Md),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
    ) {
        listOf(
            InpaintModelStatus.NotInstalled,
            InpaintModelStatus.Failed,
            InpaintModelStatus.Queued(wait = ModelDownloadWait.Battery),
            InpaintModelStatus.Downloading(bytes = 212_000_000, total = 560_000_000),
            InpaintModelStatus.Installed,
        ).forEach { EraserModelPanel(it, InpaintModelCatalog.Generative, EraserModelTexts.Generative) }
    }
}

private val previewLooks = listOf(
    "builtin:vivid", "builtin:natural", "builtin:warm", "builtin:cool", "builtin:golden", "builtin:film",
    "builtin:fade", "builtin:teal_orange", "builtin:pastel", "builtin:dramatic", "builtin:mono", "builtin:noir",
)
private const val CustomA = "custom:123e4567-e89b-12d3-a456-426614174000"
private const val CustomB = "custom:123e4567-e89b-12d3-a456-426614174001"

/** The fake photo tinted differently per look, standing in for graded 256 px thumbnails. */
private fun fakeLookThumbnails(photo: Bitmap, ids: List<String>): Map<String, Bitmap> = ids.withIndex().associate { (i, id) ->
    val hue = i * 30f
    val thumbnail = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888)
    val paint = Paint().apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply {
            setRotate(0, hue); postConcat(android.graphics.ColorMatrix().apply { setRotate(1, hue / 2f) })
        })
    }
    Canvas(thumbnail).drawBitmap(Bitmap.createScaledBitmap(photo, 256, 192, true), 0f, 0f, paint)
    id to thumbnail
}

@Composable
private fun EditorAt(
    initial: PhotoEditorInitialUi,
    state: (Bitmap) -> PhotoEditorContentState,
) = DriverFrame {
    val photo = remember { fakePhoto() }
    CompositionLocalProvider(LocalPhotoEditorInitialUi provides initial) {
        PhotoEditorContent(
            layoutStore = driverLayoutStore(),
            state = state(photo),
            onBack = {},
            onSaveCopy = {},
            onApply = {},
            onUndo = {},
            onRedo = {},
            onOpenWith = {},
        )
    }
}

/** Eraser: paint (swipe on photo-editor-preview), then Apply shows the busy state; it never finishes. */
@Preview
@Composable
fun PhotoEraserProcessingPreview() = DriverFrame {
    val photo = remember { fakePhoto() }
    var processing by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalPhotoEditorInitialUi provides PhotoEditorInitialUi(tool = PhotoEditorTool.ObjectEraser)) {
        PhotoEditorContent(
            layoutStore = driverLayoutStore(),
            state = PhotoEditorContentState(preview = photo, originalPreview = photo, canUndo = true, isExperimentalProcessing = processing),
            onBack = {},
            onSaveCopy = {},
            onApply = {},
            onUndo = {},
            onRedo = {},
            onApplyObjectErase = { processing = true },
        )
    }
}

/** Adjust tab with Highlights selected and two edited tiles. */
@Preview
@Composable
fun PhotoAdjustPreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Adjust, adjustTile = PhotoAdjustTile.Highlights)) { photo ->
    PhotoEditorContentState(
        preview = photo, originalPreview = photo, isDirty = true, canUndo = true,
        adjust = EditOperation.Adjust(mapOf(AdjustKey.Highlights to 0.35f, AdjustKey.Contrast to -0.2f)),
    )
}

/** Adjust tab, Color mix: eight swatches and the Hue / Saturation / Luminance sliders. */
@Preview
@Composable
fun PhotoColorMixPreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Adjust, adjustTile = PhotoAdjustTile.ColorMix)) { photo ->
    PhotoEditorContentState(
        preview = photo, originalPreview = photo, isDirty = true, canUndo = true,
        colorMix = EditOperation.ColorMix.Neutral.withBand(ColorMixHue.Blue, ColorMixBand(hue = 0.2f, saturation = 0.45f)),
    )
}

/** Filters tab with graded thumbnails and a selected look at 60 % intensity. */
@Preview
@Composable
fun PhotoFiltersPreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Filters)) { photo ->
    PhotoEditorContentState(
        preview = photo, originalPreview = photo, isDirty = true, canUndo = true,
        look = EditOperation.Look("builtin:warm", 0.6f),
        lookThumbnails = fakeLookThumbnails(photo, previewLooks),
    )
}

/** My filters: the create card and two saved looks, one selected. */
@Preview
@Composable
fun PhotoMyFiltersPreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Filters, looksTab = PhotoLooksTab.Mine)) { photo ->
    PhotoEditorContentState(
        preview = photo, originalPreview = photo, isDirty = true, canUndo = true,
        look = EditOperation.Look(CustomA, 0.8f),
        customLooks = listOf(PhotoCustomLook(CustomA, "Sunset"), PhotoCustomLook(CustomB, "Moody forest walk")),
        lookThumbnails = fakeLookThumbnails(photo, listOf(CustomA, CustomB)),
    )
}

/** Crop tool in Perspective mode: draggable corners over the photo plus the keystone sliders. */
@Preview
@Composable
fun PhotoCropPerspectivePreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Crop, cropTool = PhotoCropTool.Perspective)) { photo ->
    PhotoEditorContentState(
        preview = photo, originalPreview = photo, cropSourcePreview = photo,
        perspective = EditOperation.Perspective(withHorizontalKeystone(withVerticalKeystone(IdentityCorners, 0.5f), -0.2f)),
    )
}

/** Crop tool with the aspect ratio chips. */
@Preview
@Composable
fun PhotoCropPreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Crop)) { photo ->
    PhotoEditorContentState(preview = photo, originalPreview = photo, cropSourcePreview = photo)
}

/** The tool search open over the Adjust tab. */
@Preview
@Composable
fun PhotoToolSearchPreview() = EditorAt(PhotoEditorInitialUi(tool = PhotoEditorTool.Adjust, searchOpen = true)) { photo ->
    PhotoEditorContentState(preview = photo, originalPreview = photo)
}

@Composable
private fun DriverFrame(content: @Composable () -> Unit) {
    LightforgeTheme { Surface(Modifier.fillMaxSize(), content = content) }
}

/** A 4:3 dusk gradient standing in for a decoded photo. */
private fun fakePhoto(): Bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).also { bitmap ->
    val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, 900f, intArrayOf(0xFF1E3A5F.toInt(), 0xFFE07A5F.toInt(), 0xFFF2CC8F.toInt()), null, Shader.TileMode.CLAMP)
    }
    Canvas(bitmap).drawRect(0f, 0f, 1200f, 900f, paint)
}

/** Save in flight with an exact fraction: determinate ring with the percentage. */
@Preview
@Composable
fun PhotoEditorSavingDeterminatePreview() = DriverFrame {
    val photo = remember { fakePhoto() }
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(
            preview = photo, originalPreview = photo, isDirty = true, canUndo = true, isExporting = true,
            saveProgress = EditorSaveProgress(EditorSaveStage.Saving, 0.42f),
        ),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
    )
}

/** Save in flight whose length is unknown (library refresh): indeterminate ring, plus the wait hint after Back. */
@Preview
@Composable
fun PhotoEditorSavingIndeterminatePreview() = DriverFrame {
    val photo = remember { fakePhoto() }
    PhotoEditorContent(
        layoutStore = driverLayoutStore(),
        state = PhotoEditorContentState(
            preview = photo, originalPreview = photo, isDirty = true, canUndo = true, isExporting = true,
            saveProgress = EditorSaveProgress(EditorSaveStage.AddingToLibrary),
        ),
        onBack = {},
        onSaveCopy = {},
        onApply = {},
        onUndo = {},
        onRedo = {},
    )
}
