package com.librestatic.lightforge.feature.videoeditor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.InMemoryMediaEditorLayoutStore
import com.librestatic.lightforge.core.editing.video.SlowMotionSegment
import com.librestatic.lightforge.core.editing.video.VideoAspectMode
import com.librestatic.lightforge.core.editing.video.VideoAspectOverride
import com.librestatic.lightforge.core.editing.video.VideoEncoderCapabilities
import com.librestatic.lightforge.core.editing.video.VideoEncoderSupport
import com.librestatic.lightforge.core.editing.video.VideoExportPhase
import com.librestatic.lightforge.core.editing.video.VideoOutputCodec
import com.librestatic.lightforge.core.editing.video.VideoOutputSettings
import com.librestatic.lightforge.core.editing.video.VideoSourceInfo

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// Each one feeds fake state into the real production composable. There is no player in the
// headless renderer, so the preview pane shows its "unavailable" state and the filmstrip shows
// its placeholders; layout, tools, timeline and panels are the real ones.

/** Video editor with an edit history and a slow-motion range. Driver: `VideoEditorPreview`. */
@Preview
@Composable
fun VideoEditorPreview() = DriverFrame {
    var state by remember {
        mutableStateOf(
            VideoEditorContentState(
                durationMillis = 18_000,
                trimStartMillis = 1_200,
                trimEndMillis = 15_600,
                currentMillis = 4_000,
                canUndo = true,
                isDirty = true,
                slowMotionSegments = listOf(SlowMotionSegment(id = "s1", startMillis = 6_000, endMillis = 8_500, speed = 0.25f)),
            ),
        )
    }
    VideoEditorContent(
        sessionId = "driver-video-editor",
        state = state,
        controller = null,
        onBack = {},
        onSaveCopy = {},
        onSpeedChange = { state = state.copy(speed = it) },
        onOriginalVolumeChange = { state = state.copy(originalAudioVolume = it) },
        onChooseMusic = {},
        onRemoveMusic = {},
        onSeek = {},
        onTrimChange = { start, end -> state = state.copy(trimStartMillis = start, trimEndMillis = end) },
        onColorGradeChange = { state = state.copy(colorGrade = it) },
    )
}

/** Editor right after saving a copy, with its notice. Driver: `VideoEditorSavedPreview`. */
@Preview
@Composable
fun VideoEditorSavedPreview() = DriverFrame {
    VideoEditorContent(
        sessionId = "driver-video-editor-saved",
        state = VideoEditorContentState(durationMillis = 23_000, trimEndMillis = 23_000, statusMessage = "Copia guardada"),
        controller = null,
        onBack = {},
        onSaveCopy = {},
        onSpeedChange = {},
        onOriginalVolumeChange = {},
        onChooseMusic = {},
        onRemoveMusic = {},
        onSeek = {},
        onTrimChange = { _, _ -> },
        onColorGradeChange = {},
    )
}

/** An export at 24 % that can go on in the background. Driver: `VideoEditorExportingPreview`. */
@Preview
@Composable
fun VideoEditorExportingPreview() = DriverFrame {
    VideoEditorContent(
        sessionId = "driver-video-editor-exporting",
        state = VideoEditorContentState(
            durationMillis = 23_000,
            trimEndMillis = 23_000,
            isExporting = true,
            exportProgress = 0.24f,
            exportPhase = VideoExportPhase.Rendering,
        ),
        controller = null,
        onBack = {},
        onSaveCopy = {},
        onSpeedChange = {},
        onOriginalVolumeChange = {},
        onChooseMusic = {},
        onRemoveMusic = {},
        onSeek = {},
        onTrimChange = { _, _ -> },
        onColorGradeChange = {},
        onContinueInBackground = {},
    )
}

/** Speed tool at 0.5x with one slow-motion segment, so the interpolation toggle shows. Driver: `VideoSpeedControlsPreview`. */
@Preview
@Composable
fun VideoSpeedControlsPreview() = DriverFrame {
    var state by remember {
        mutableStateOf(
            VideoEditorContentState(
                durationMillis = 18_000,
                trimEndMillis = 18_000,
                speed = 0.5f,
                slowMotionSegments = listOf(SlowMotionSegment(id = "s1", startMillis = 6_000, endMillis = 8_500, speed = 0.25f)),
                selectedSlowMotionSegmentId = "s1",
            ),
        )
    }
    SpeedControls(
        state = state,
        currentMillis = 4_000,
        onSpeedChange = { state = state.copy(speed = it) },
        onMarkIn = {},
        onMarkOut = {},
        onSelect = {},
        onUpdate = {},
        onDelete = {},
        onInterpolateSlowMotionChange = { state = state.copy(interpolateSlowMotion = it) },
    )
}

/** Speed tool with nothing advanced in use: speeds and result up front, Advanced slow motion collapsed. */
@Preview
@Composable
fun VideoSpeedControlsSimplePreview() = DriverFrame {
    var state by remember {
        mutableStateOf(VideoEditorContentState(durationMillis = 18_000, trimEndMillis = 18_000, speed = 0.5f, interpolateSlowMotion = false))
    }
    SpeedControls(
        state = state,
        currentMillis = 4_000,
        onSpeedChange = { state = state.copy(speed = it) },
        onMarkIn = {},
        onMarkOut = {},
        onSelect = {},
        onUpdate = {},
        onDelete = {},
        onInterpolateSlowMotionChange = { state = state.copy(interpolateSlowMotion = it) },
    )
}

/** The filmstrip half loaded, coarse to fine: frames where decoded, placeholders elsewhere. */
@Preview(heightDp = 200)
@Composable
fun VideoFilmstripLoadingPreview() = DriverFrame {
    val loaded = remember { VideoFilmstripLoader.progressiveOrder(FilmstripFrameCount).take(4).toSet() }
    val frames = remember { List(FilmstripFrameCount) { index -> if (index in loaded) fakeFrame(index) else null } }
    var position by remember { mutableIntStateOf(4_000) }
    VideoFilmstripTimeline(
        frames = frames,
        durationMillis = 18_000,
        trimStartMillis = 1_200,
        trimEndMillis = 15_600,
        positionMillis = position.toLong(),
        onSeek = { position = it.toInt() },
        onTrimChange = { _, _ -> },
        slowMotionSegments = emptyList(),
    )
}

/**
 * The HikVision CCTV clip from the bug report: a 16:9 scene squeezed into 960×1088 HEVC that
 * claims 25 fps but delivers about 15.
 */
private val CctvSource = VideoSourceInfo(
    width = 960,
    height = 1088,
    frameRate = 15f,
    nominalFrameRate = 25f,
    videoBitrate = 979_000,
    audioBitrate = 15_500,
    videoMimeType = "video/hevc",
    audioMimeType = "audio/mp4a-latm",
    durationMs = 73_000,
    hasAudio = true,
    sizeBytes = 8_700_000,
)

/** A typical phone: hardware H.264 and HEVC, AV1 only in software. */
private val PhoneEncoders = VideoEncoderCapabilities(
    h264 = VideoEncoderSupport(maxWidth = 4096, maxHeight = 2304),
    hevc = VideoEncoderSupport(maxWidth = 4096, maxHeight = 2304),
    av1 = VideoEncoderSupport(maxWidth = 2048, maxHeight = 2048, hardwareAccelerated = false),
    hevcMain10 = true,
)

private val CctvState = VideoEditorContentState(
    durationMillis = 73_000,
    trimEndMillis = 73_000,
    output = VideoOutputSettings(aspect = VideoAspectOverride.Forced(16, 9, VideoAspectMode.Stretch)),
    outputSource = CctvSource,
    outputEncoders = PhoneEncoders,
    supportedOutputCodecs = VideoOutputCodec.entries.filter(PhoneEncoders::supports).toSet(),
    isHevcMain10Available = true,
    isDirty = true,
)

/** Output tool on its own, CCTV source with Forced 16:9 Stretch. Driver: `VideoOutputSettingsPreview`. */
@Preview
@Composable
fun VideoOutputSettingsPreview() = DriverFrame {
    var state by remember { mutableStateOf(CctvState) }
    VideoOutputControls(state = state, onChange = { state = state.copy(output = it) })
}

/**
 * Whole editor for the CCTV clip with a forced 16:9 aspect: the preview frame is reshaped (open the
 * Output tool with `click tag=video-editor-tool-bar` + text selectors to change it live).
 * Driver: `VideoEditorForcedAspectPreview`.
 */
@Preview
@Composable
fun VideoEditorForcedAspectPreview() = DriverFrame {
    var state by remember { mutableStateOf(CctvState) }
    VideoEditorContent(
        sessionId = "driver-video-editor-forced-aspect",
        state = state,
        controller = null,
        onBack = {},
        onSaveCopy = {},
        onSpeedChange = { state = state.copy(speed = it) },
        onOriginalVolumeChange = { state = state.copy(originalAudioVolume = it) },
        onChooseMusic = {},
        onRemoveMusic = {},
        onSeek = {},
        onTrimChange = { start, end -> state = state.copy(trimStartMillis = start, trimEndMillis = end) },
        onOutputSettingsChange = { state = state.copy(output = it) },
    )
}

/**
 * Whole editor for a 1920×1080 phone clip. In a square window (an unfolded foldable) the 16:9
 * preview spans the full width on top with the tools below it. Driver:
 * `start VideoEditorWideSourcePreview --qualifiers w760dp-h700dp`, then open Color → Advanced.
 */
@Preview(widthDp = 760, heightDp = 700)
@Composable
fun VideoEditorWideSourcePreview() = DriverFrame {
    var state by remember { mutableStateOf(WideState) }
    VideoEditorContent(
        sessionId = "driver-video-editor-wide-source",
        state = state,
        controller = null,
        onBack = {},
        onSaveCopy = {},
        onSpeedChange = { state = state.copy(speed = it) },
        onOriginalVolumeChange = { state = state.copy(originalAudioVolume = it) },
        onChooseMusic = {},
        onRemoveMusic = {},
        onSeek = {},
        onTrimChange = { start, end -> state = state.copy(trimStartMillis = start, trimEndMillis = end) },
        onColorGradeChange = { state = state.copy(colorGrade = it) },
        onOutputSettingsChange = { state = state.copy(output = it) },
    )
}

private val WideState = CctvState.copy(
    durationMillis = 24_000,
    trimEndMillis = 24_000,
    output = VideoOutputSettings(),
    outputSource = CctvSource.copy(width = 1920, height = 1080, frameRate = 30f, nominalFrameRate = 30f, durationMs = 24_000),
)

/**
 * Whole editor for a 9:21 phone clip (1080×2520) in a portrait window: it opens beside the panel,
 * and the layout switch cycles the other arrangements. Driver:
 * `start VideoEditorTallSourcePreview`, then `click tag=video-editor-layout-switch`.
 */
@Preview(widthDp = 412, heightDp = 915)
@Composable
fun VideoEditorTallSourcePreview() = DriverFrame {
    LayoutChoiceEditor(sessionId = "driver-video-editor-tall-source", width = 1080, height = 2520)
}

/** Whole editor for a 9:16 phone clip (1080×1920) in a portrait window: it opens stacked with a larger video. */
@Preview(widthDp = 412, heightDp = 915)
@Composable
fun VideoEditorPortraitSourcePreview() = DriverFrame {
    LayoutChoiceEditor(sessionId = "driver-video-editor-portrait-source", width = 1080, height = 1920)
}

/** The real editor with an in-memory layout store, so nothing is written to the device preferences. */
@Composable
private fun LayoutChoiceEditor(sessionId: String, width: Int, height: Int) {
    var state by remember {
        mutableStateOf(
            WideState.copy(outputSource = CctvSource.copy(width = width, height = height, frameRate = 30f, nominalFrameRate = 30f)),
        )
    }
    val layoutStore = remember { InMemoryMediaEditorLayoutStore() }
    VideoEditorContent(
        sessionId = sessionId,
        state = state,
        controller = null,
        onBack = {},
        onSaveCopy = {},
        onSpeedChange = { state = state.copy(speed = it) },
        onOriginalVolumeChange = { state = state.copy(originalAudioVolume = it) },
        onChooseMusic = {},
        onRemoveMusic = {},
        onSeek = {},
        onTrimChange = { start, end -> state = state.copy(trimStartMillis = start, trimEndMillis = end) },
        onColorGradeChange = { state = state.copy(colorGrade = it) },
        onOutputSettingsChange = { state = state.copy(output = it) },
        layoutStore = layoutStore,
    )
}

@Composable
private fun DriverFrame(content: @Composable () -> Unit) {
    LightforgeTheme { Surface(Modifier.fillMaxSize(), content = content) }
}

private fun fakeFrame(index: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(160, 96, Bitmap.Config.ARGB_8888)
    val hue = index * 40f
    val start = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
    val end = android.graphics.Color.HSVToColor(floatArrayOf((hue + 60f) % 360f, 0.7f, 0.45f))
    Canvas(bitmap).drawRect(
        0f, 0f, 160f, 96f,
        Paint().apply { shader = LinearGradient(0f, 0f, 160f, 96f, start, end, Shader.TileMode.CLAMP) },
    )
    return bitmap
}

/** The export card in the app's own colours, for the pairs the dynamic palette does not show. */
@Composable
fun VideoExportCardPreview() = LightforgeTheme(dynamicColor = false) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            VideoExportProgressCard(0.24f, VideoExportPhase.Rendering, onCancel = {}, onContinueInBackground = {})
            VideoExportProgressCard(null, null, onCancel = {})
        }
    }
}
