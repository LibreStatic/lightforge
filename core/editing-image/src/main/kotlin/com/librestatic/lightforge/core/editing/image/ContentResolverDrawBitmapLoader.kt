package com.librestatic.lightforge.core.editing.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlin.math.max

/** Decodes image layers from content URIs, subsampled so the result is no smaller than the requested size needs. */
class ContentResolverDrawBitmapLoader(private val resolver: ContentResolver) : DrawBitmapLoader {
    override fun load(uri: String, maxWidth: Int, maxHeight: Int): Bitmap? = runCatching {
        val parsed = Uri.parse(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        resolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()

    internal companion object {
        /** Largest power-of-two subsample that still leaves the decoded image at least the requested size. */
        fun sampleSize(width: Int, height: Int, wantedWidth: Int, wantedHeight: Int): Int {
            var sample = 1
            while (width / (sample * 2) >= max(1, wantedWidth) && height / (sample * 2) >= max(1, wantedHeight)) sample *= 2
            return sample
        }
    }
}
