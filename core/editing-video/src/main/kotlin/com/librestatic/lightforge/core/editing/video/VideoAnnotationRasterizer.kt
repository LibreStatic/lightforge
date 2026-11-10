package com.librestatic.lightforge.core.editing.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import com.librestatic.lightforge.core.annotation.AnnotationAppearance
import com.librestatic.lightforge.core.annotation.AnnotationPainter

internal object VideoAnnotationRasterizer {
    fun draw(
        layers: List<VideoAnnotationLayer>,
        presentationTimeMillis: Long,
        inkBitmap: Bitmap,
        maskBitmap: Bitmap,
    ) {
        val inkCanvas = Canvas(inkBitmap).apply { drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR) }
        val maskCanvas = Canvas(maskBitmap).apply { drawColor(Color.BLACK) }
        layers.asSequence()
            .filter { presentationTimeMillis in it.startMillis until it.endMillis }
            .forEach { layer -> drawLayer(layer, presentationTimeMillis, inkCanvas, maskCanvas) }
    }

    private fun drawLayer(layer: VideoAnnotationLayer, timeMillis: Long, ink: Canvas, mask: Canvas) {
        val target = if (layer.style.appearance in setOf(
                AnnotationAppearance.Blur,
                AnnotationAppearance.Mosaic,
            )
        ) mask else ink
        AnnotationPainter.draw(target, layer.shape, layer.points, layer.style, layer.transformAt(timeMillis))
    }
}
