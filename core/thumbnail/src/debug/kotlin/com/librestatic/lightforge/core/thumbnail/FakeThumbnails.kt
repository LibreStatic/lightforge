package com.librestatic.lightforge.core.thumbnail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

// Debug-only helper for tools/compose-driver previews: fake photo content (not UI color) so tiles show a
// deterministic, distinguishable gradient per item instead of the grey placeholder.

private val Palette = intArrayOf(
    0xFF7A8F6B.toInt(), 0xFF8C6E5A.toInt(), 0xFF5D7A99.toInt(), 0xFFA38B5C.toInt(),
    0xFF6F5F8C.toInt(), 0xFF5C8F8A.toInt(), 0xFF9A6070.toInt(), 0xFF8A8A5A.toInt(),
)

/** Diagonal two-tone gradient chosen from [ThumbnailRequest.mediaKey]'s id; same item, same bitmap. */
object FakeThumbnailSource : ThumbnailSource {
    override fun load(request: ThumbnailRequest, cancellationSignal: android.os.CancellationSignal): Bitmap {
        val id = request.mediaKey.mediaStoreId
        val fromIndex = Math.floorMod(id, Palette.size.toLong()).toInt()
        // Offset 1..size-1, so the two ends never share a palette entry.
        val toIndex = (fromIndex + 1 + Math.floorMod(id / Palette.size, Palette.size - 1L).toInt()) % Palette.size
        val from = Palette[fromIndex]
        val to = Palette[toIndex]
        val width = request.widthPx.coerceAtMost(256)
        val height = request.heightPx.coerceAtMost(256)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val paint = Paint().apply { shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), from, to, Shader.TileMode.CLAMP) }
            Canvas(bitmap).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
    }
}

fun fakeThumbnailLoader(): ThumbnailLoader =
    ThumbnailLoader(FakeThumbnailSource, maxCacheBytes = 16L * 1024 * 1024, threadCount = 1)
