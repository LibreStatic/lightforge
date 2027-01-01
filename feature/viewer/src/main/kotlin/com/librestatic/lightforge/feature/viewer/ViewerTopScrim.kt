package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.viewer.textselect.fitCenterRect
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How dark the gradient behind the top bar must be for its white date and buttons to stay readable over the
 * part of the photo they cover. The opacity comes from that part's brightness, so a dark photo keeps a light
 * veil and a white or HDR one gets a stronger one.
 */
internal object TopScrimPolicy {
    /** Always some veil: the system's status icons share the area. */
    const val MinAlpha = 0.25f
    const val MaxAlpha = 0.82f

    /** Videos already sit under the full-screen veil that their controls bring. */
    const val VideoAlpha = 0.36f

    /** White text on this encoded grey has a 4.5:1 contrast. */
    private const val ReadableBackground = 0.465f

    /** The few brightest samples are specks of light, not something a letter could get lost in. */
    private const val BrightShare = 0.95f

    /**
     * Opacity for a background of [brightness] (0 to 1, as encoded in sRGB). [headroom] is how many times brighter
     * than the interface's white the photo's highlights are shown: 1 for a normal photo, more for HDR.
     */
    fun alphaFor(brightness: Float, headroom: Float = 1f): Float {
        val encoded = brightness.coerceIn(0f, 1f)
        // A gain map lifts the highlights and leaves the shadows alone.
        val shown = toLinear(encoded) * (1f + (headroom.coerceAtLeast(1f) - 1f) * encoded * encoded)
        val background = toEncoded(shown)
        if (background <= ReadableBackground) return MinAlpha
        return (1f - ReadableBackground / background).coerceIn(MinAlpha, MaxAlpha)
    }

    /**
     * Brightness of the area of a photo under the bar, from its [samples]; 0 when the photo leaves that area black.
     * [photo] is where the whole photo is drawn and [barHeight] how far down the bar reaches, in the same pixels.
     */
    fun brightnessUnderBar(samples: LumaGrid, photo: Rect, barHeight: Float): Float {
        if (photo.isEmpty || photo.top >= barHeight) return 0f
        val covered = ((barHeight - photo.top) / photo.height).coerceIn(0f, 1f)
        return samples.brightest(rows = (covered * samples.height).roundToInt().coerceIn(1, samples.height), share = BrightShare)
    }

    private fun toLinear(value: Float): Float =
        if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

    private fun toEncoded(value: Float): Float =
        if (value <= 0.0031308f) value * 12.92f else 1.055f * value.pow(1f / 2.4f) - 0.055f
}

/** Brightness samples (0 to 1) of a photo, row by row from the top, whatever its shape. */
internal class LumaGrid(val width: Int, val height: Int, private val values: FloatArray) {
    init { require(values.size == width * height) }

    /** The brightness that [share] of the samples in the first [rows] rows do not exceed. */
    fun brightest(rows: Int, share: Float): Float {
        val top = values.copyOf(rows.coerceIn(1, height) * width)
        top.sort()
        return top[(share * (top.size - 1)).roundToInt().coerceIn(0, top.lastIndex)]
    }
}

private const val SampleSide = 96
private const val ScrimFadeMillis = 200

private fun lumaGrid(bitmap: Bitmap): LumaGrid? = try {
    val scaled = Bitmap.createScaledBitmap(bitmap, SampleSide, SampleSide, true)
    // Hardware and wide-colour bitmaps can't be read directly.
    val readable = if (scaled.config == Bitmap.Config.ARGB_8888) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false)
    val pixels = IntArray(SampleSide * SampleSide)
    readable.getPixels(pixels, 0, SampleSide, 0, 0, SampleSide, SampleSide)
    LumaGrid(SampleSide, SampleSide, FloatArray(pixels.size) { index ->
        val pixel = pixels[index]
        (0.299f * (pixel shr 16 and 0xFF) + 0.587f * (pixel shr 8 and 0xFF) + 0.114f * (pixel and 0xFF)) / 255f
    })
} catch (_: RuntimeException) {
    // The bitmap was recycled while the person moved on to another photo.
    null
}

private class SampledPhoto(val grid: LumaGrid, val width: Int, val height: Int)

/**
 * Opacity of the top bar's gradient for the photo on screen. While the photo has not been read yet, or cannot be,
 * it assumes a white one. A zoomed photo can put any of its parts under the bar, so all of it counts.
 */
@Composable
internal fun rememberTopScrimAlpha(
    kind: MediaKind,
    photoState: PhotoLoadState?,
    zoomed: Boolean,
    viewerSize: IntSize,
    barHeightPx: Int,
    headroom: Float,
): State<Float> {
    val bitmap = when (photoState) {
        is PhotoLoadState.Thumbnail -> photoState.bitmap
        is PhotoLoadState.Ready -> (photoState.drawable as? BitmapDrawable)?.bitmap
        else -> null
    }
    // Keeps the previous photo's result until the next one is read, so paging doesn't flash.
    val unreadable = bitmap == null && photoState is PhotoLoadState.Ready
    val sampled by produceState<SampledPhoto?>(null, bitmap, unreadable) {
        if (bitmap == null && !unreadable) return@produceState
        value = if (bitmap == null || bitmap.isRecycled) null else {
            val width = bitmap.width
            val height = bitmap.height
            withContext(Dispatchers.Default) { lumaGrid(bitmap) }?.let { SampledPhoto(it, width, height) }
        }
    }
    val photo = sampled
    val target = when {
        kind == MediaKind.Video -> TopScrimPolicy.VideoAlpha
        photo == null || viewerSize == IntSize.Zero || barHeightPx == 0 -> TopScrimPolicy.alphaFor(1f, headroom)
        else -> {
            val placed = fitCenterRect(photo.width.toFloat(), photo.height.toFloat(), viewerSize)
            val reach = if (zoomed) max(viewerSize.height.toFloat(), placed.bottom) else barHeightPx.toFloat()
            TopScrimPolicy.alphaFor(TopScrimPolicy.brightnessUnderBar(photo.grid, placed, reach), headroom)
        }
    }
    return animateFloatAsState(target, tween(ScrimFadeMillis), label = "viewer-top-scrim")
}

/** Even darkness down to the end of the controls, then a soft fade over the last [fade], so it never looks like a bar. */
internal fun Modifier.viewerTopScrim(alpha: () -> Float, fade: Dp): Modifier = drawBehind {
    val opacity = alpha()
    val solid = (1f - fade.toPx() / size.height).coerceIn(0f, 1f)
    fun stop(progress: Float, share: Float) = (solid + (1f - solid) * progress) to Color.Black.copy(alpha = opacity * share)
    drawRect(
        Brush.verticalGradient(
            0f to Color.Black.copy(alpha = opacity),
            stop(0f, 1f),
            stop(0.25f, 0.84f),
            stop(0.5f, 0.5f),
            stop(0.75f, 0.16f),
            stop(1f, 0f),
        ),
    )
}
