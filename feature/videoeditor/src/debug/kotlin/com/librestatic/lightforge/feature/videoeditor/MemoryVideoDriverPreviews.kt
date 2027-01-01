package com.librestatic.lightforge.feature.videoeditor

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.editing.video.MemoryVideoPhase
import com.librestatic.lightforge.core.editing.video.MemoryVideoProgress
import com.librestatic.lightforge.core.editing.video.MemoryVideoSource
import kotlinx.coroutines.awaitCancellation

// Debug-only, zero-argument entry points for tools/compose-driver: the real screen over drawn photos
// and an export that writes nothing.

private val sources = List(14) { MemoryVideoSource(Uri.parse("content://media/external_primary/images/media/${it + 1}"), 1, 1) }

private fun drawn(source: MemoryVideoSource, width: Int, height: Int): ImageBitmap {
    val hue = ((source.uri.lastPathSegment?.toInt() ?: 0) * 47 % 360).toFloat()
    val photoWidth = minOf(width, height * 4 / 3)
    val size = Size(photoWidth.toFloat(), height.toFloat())
    val brush = Brush.linearGradient(listOf(Color.hsv(hue, 0.35f, 0.95f), Color.hsv((hue + 40f) % 360f, 0.7f, 0.45f)), Offset.Zero, Offset(size.width, size.height))
    return ImageBitmap(photoWidth, height).also { bitmap ->
        Canvas(bitmap).drawRect(0f, 0f, size.width, size.height, Paint().also { brush.applyTo(size, it, 1f) })
    }
}

@Composable
private fun Video(photos: Int = 14, leaveInBackground: (() -> Boolean)? = null, export: MemoryVideoExport) = LightforgeTheme {
    MemoryVideoScreen("A weekend in the mountains", remember(photos) { sources.take(photos) }, onBack = {},
        loadImage = { source, width, height -> drawn(source, width, height) }, export = export, leaveInBackground = leaveInBackground)
}

/** Creating it finishes at once, which leads to the last step. */
@Preview
@Composable
fun MemoryVideoPreview() = Video { _, _ -> Uri.parse("content://media/external_primary/video/media/1") }

/** Creating it stays halfway, to look at that step and cancel it. */
@Preview
@Composable
fun MemoryVideoCreatingPreview() = Video { _, onProgress ->
    onProgress(MemoryVideoProgress(MemoryVideoPhase.Encoding, 42))
    awaitCancellation()
}

/** The same step where the video can go on without the screen, as in the app. */
@Preview
@Composable
fun MemoryVideoCreatingBackgroundPreview() = Video(leaveInBackground = { true }) { _, onProgress ->
    onProgress(MemoryVideoProgress(MemoryVideoPhase.Encoding, 42))
    awaitCancellation()
}

/** Creating it fails. */
@Preview
@Composable
fun MemoryVideoFailurePreview() = Video(photos = 1) { _, _ -> error("preview") }
