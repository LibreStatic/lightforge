package com.librestatic.lightforge.feature.viewer.slideshow

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.preferences.SlideshowSettings
import com.librestatic.lightforge.core.preferences.SlideshowTransition
import com.librestatic.lightforge.feature.viewer.PhotoLoadState

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// They feed fake state into the real SlideshowScreen and SlideshowOptionsSheet.

/** The slideshow stage with its controls shown; a tap on the stage hides or shows them. */
@Preview
@Composable
fun SlideshowPreview() = LightforgeTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SlideshowPreviewStage(initialControls = true, initialPaused = false)
    }
}

/** The stage paused, so the control pill shows the play action. */
@Preview
@Composable
fun SlideshowPausedPreview() = LightforgeTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SlideshowPreviewStage(initialControls = true, initialPaused = true)
    }
}

/** The options sheet an entry point opens before starting. */
@Preview
@Composable
fun SlideshowOptionsPreview() = LightforgeTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        var settings by remember { mutableStateOf(SlideshowSettings()) }
        SlideshowOptionsSheet(
            settings = settings,
            onSettingsChange = { settings = it },
            onDismiss = {},
            onStart = {},
        )
    }
}

@Composable
private fun SlideshowPreviewStage(initialControls: Boolean, initialPaused: Boolean) {
    val context = LocalContext.current
    val slide = remember {
        val photo = PhotoLoadState.Ready(
            drawable = BitmapDrawable(context.resources, fakePhoto(1600, 1000, seed = 5)),
            isAnimated = false,
            supportsDeepZoom = false,
            deepZoomUnavailableReason = null,
        )
        SlideshowSlide(SlideshowItem(PreviewSlideshowMedia(5), Uri.parse("content://preview/5")), photo, generation = 0)
    }
    var controls by remember { mutableStateOf(initialControls) }
    var paused by remember { mutableStateOf(initialPaused) }
    SlideshowScreen(
        slide = slide,
        videoController = null,
        transition = SlideshowTransition.Fade,
        intervalMillis = 5_000L,
        paused = paused,
        controlsVisible = controls,
        positionLabel = "5 / 48",
        onToggleControls = { controls = !controls },
        onTogglePause = { paused = !paused },
        onPrevious = {},
        onNext = {},
        onOptions = {},
        onClose = {},
    )
}

private class PreviewSlideshowMedia(private val id: Long) : ViewerMedia {
    override val viewerId: String get() = "preview:$id"
    override val mediaKey: MediaKey get() = MediaKey("external", id)
    override val kind: MediaKind get() = MediaKind.Image
    override val generationModified: Long get() = 0
    override val timelineSortMillis: Long get() = 0
    override val width: Int get() = 1600
    override val height: Int get() = 1000
    override val durationMillis: Long get() = 0
    override val isFavorite: Boolean get() = false
    override val displayName: String get() = "PXL_$id.jpg"
}

private fun fakePhoto(width: Int, height: Int, seed: Long): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val hue = (seed * 47 % 360).toFloat()
    val start = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.85f))
    val end = android.graphics.Color.HSVToColor(floatArrayOf((hue + 60f) % 360f, 0.7f, 0.35f))
    val paint = Paint().apply {
        shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), start, end, Shader.TileMode.CLAMP)
    }
    Canvas(bitmap).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    return bitmap
}
