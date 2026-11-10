package com.librestatic.lightforge.core.editing.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.librestatic.lightforge.core.annotation.AnnotationAppearance
import com.librestatic.lightforge.core.annotation.AnnotationGeometry
import com.librestatic.lightforge.core.annotation.AnnotationPainter
import com.librestatic.lightforge.core.annotation.AnnotationPoint
import com.librestatic.lightforge.core.annotation.AnnotationShape
import com.librestatic.lightforge.core.annotation.AnnotationStyle
import com.librestatic.lightforge.core.annotation.AnnotationTransform
import com.librestatic.lightforge.core.model.DrawBrush
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawPoint
import com.librestatic.lightforge.core.model.DrawShapeKind
import com.librestatic.lightforge.core.model.DrawTransform
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.RedactMode
import com.librestatic.lightforge.core.model.RedactRegion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Loads the picture behind an image layer, decoded no larger than [maxWidth] x [maxHeight]; null when unavailable. */
fun interface DrawBitmapLoader {
    fun load(uri: String, maxWidth: Int, maxHeight: Int): Bitmap?
}

/**
 * How the layers' normalized, upright-source space maps into one output frame.
 *
 * [sourceToOutput] maps upright source pixels (the [sourceWidth] x [sourceHeight] frame before any
 * recipe operation) to output pixels, so the same layers render identically in a preview, a full
 * export and an export tile; only the scale differs.
 */
class DrawGeometry(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    sourceToOutput: Matrix,
) {
    val sourceToOutput: Matrix = Matrix(sourceToOutput)

    /** Linear scale of [sourceToOutput] around the frame centre; strokes and sizes scale with it. */
    val outputScale: Float
        get() {
            val values = FloatArray(9)
            sourceToOutput.getValues(values)
            return sqrt(abs(values[Matrix.MSCALE_X] * values[Matrix.MSCALE_Y] - values[Matrix.MSKEW_X] * values[Matrix.MSKEW_Y]))
                .takeIf { it > 0f } ?: 1f
        }

    companion object {
        /**
         * Geometry for [operations] applied to an upright source of [sourceWidth] x [sourceHeight]. Reuses
         * the exact matrices of the tiled exporter, which the bitmap pipeline mirrors operation by operation.
         */
        fun forOperations(sourceWidth: Int, sourceHeight: Int, operations: List<EditOperation>): DrawGeometry {
            val plan = TiledTransformPlan(sourceWidth, sourceHeight, operations)
            return DrawGeometry(
                sourceWidth, sourceHeight, plan.outputWidth, plan.outputHeight, plan.sourceToOutputMatrix,
            )
        }

        /**
         * As [forOperations] for a decoded, not yet oriented bitmap: [orientation] (the EXIF fix-up) is applied first
         * to find the upright frame the layers are anchored to, then [operations] follow.
         */
        internal fun forOrientedSource(
            rawWidth: Int,
            rawHeight: Int,
            orientation: List<EditOperation>,
            operations: List<EditOperation>,
        ): DrawGeometry {
            if (orientation.isEmpty()) return forOperations(rawWidth, rawHeight, operations)
            val upright = TiledTransformPlan(rawWidth, rawHeight, orientation)
            return forOperations(upright.outputWidth, upright.outputHeight, operations)
        }
    }
}

/**
 * Draws [DrawLayer]s onto an already colour-graded bitmap. One implementation serves the live preview, the
 * full-frame export and the tiled export, so they agree up to resolution.
 */
object DrawLayerRasterizer {
    /**
     * Draws [layers] in order onto [target], which must be mutable and shows the output pixels of [window]
     * (output coordinates; the default is the whole frame). Blur and Mosaic read the pixels already in
     * [target], so they hide graded content and earlier layers; for a tile, [window] must include
     * [requiredMargin] pixels around the tile or the redaction can differ at the tile edge.
     */
    fun draw(
        target: Bitmap,
        layers: List<DrawLayer>,
        geometry: DrawGeometry,
        window: Rect = Rect(0, 0, target.width, target.height),
        imageLoader: DrawBitmapLoader? = null,
    ) {
        require(target.isMutable) { "Draw target must be mutable" }
        require(window.width() == target.width && window.height() == target.height)
        val canvas = Canvas(target)
        val toWindow = Matrix(geometry.sourceToOutput).apply { postTranslate(-window.left.toFloat(), -window.top.toFloat()) }
        layers.forEach { layer ->
            when (layer) {
                is DrawLayer.Redact -> redact(target, canvas, layer, geometry, toWindow, window)
                else -> {
                    canvas.save()
                    canvas.concat(toWindow)
                    drawSourceSpace(canvas, layer, geometry, imageLoader)
                    canvas.restore()
                }
            }
        }
    }

    /** The layers whose painted area can touch [outputRect] (a conservative test), in their original order. */
    fun layersIntersecting(layers: List<DrawLayer>, geometry: DrawGeometry, outputRect: Rect): List<DrawLayer> =
        layers.filter { outputBounds(it, geometry).let { bounds -> RectF.intersects(bounds, RectF(outputRect)) } }

    /**
     * Pixels of context a tile needs around itself so Blur and Mosaic layers touching it match a
     * full-frame render; 0 when [layers] hold no redaction.
     */
    fun requiredMargin(layers: List<DrawLayer>, geometry: DrawGeometry): Int {
        val minDimension = min(geometry.outputWidth, geometry.outputHeight)
        return layers.filterIsInstance<DrawLayer.Redact>().maxOfOrNull { layer ->
            when (layer.mode) {
                RedactMode.Blur -> 3 * boxRadius(blurRadius(layer.intensity, minDimension)) + 2
                RedactMode.Mosaic -> mosaicCell(layer.intensity, minDimension) + 2
            }
        } ?: 0
    }

    // region geometry ---------------------------------------------------------------------------

    private fun minSide(geometry: DrawGeometry) = min(geometry.sourceWidth, geometry.sourceHeight).toFloat()

    private fun point(point: DrawPoint) = AnnotationPoint(point.x, point.y)

    private fun transform(transform: DrawTransform) = AnnotationTransform(
        transform.translationX, transform.translationY, transform.scaleX, transform.scaleY, transform.rotationDegrees,
    )

    private fun shapeKind(kind: DrawShapeKind) = when (kind) {
        DrawShapeKind.Line -> AnnotationShape.Line
        DrawShapeKind.Arrow -> AnnotationShape.Arrow
        DrawShapeKind.Rectangle -> AnnotationShape.Rectangle
        DrawShapeKind.Oval -> AnnotationShape.Oval
    }

    /** Points of a redact region in the form [AnnotationGeometry] expects, and the shape to build from them. */
    private fun regionPath(region: RedactRegion, transform: DrawTransform, geometry: DrawGeometry): Path {
        val width = geometry.sourceWidth.toFloat()
        val height = geometry.sourceHeight.toFloat()
        val path = when (region) {
            is RedactRegion.Brush -> {
                val points = if (region.points.size == 1) region.points + region.points else region.points
                val centreline = AnnotationGeometry.path(AnnotationShape.Freehand, points.map(::point), width, height)
                Path().also { outline ->
                    Paint().apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        strokeWidth = region.strokeWidth * minSide(geometry)
                    }.getFillPath(centreline, outline)
                }
            }
            is RedactRegion.Rect ->
                AnnotationGeometry.path(AnnotationShape.Rectangle, listOf(point(region.a), point(region.b)), width, height)
            is RedactRegion.Oval ->
                AnnotationGeometry.path(AnnotationShape.Oval, listOf(point(region.a), point(region.b)), width, height)
        }
        @Suppress("DEPRECATION")
        val bounds = RectF().also { path.computeBounds(it, true) }
        path.transform(AnnotationPainter.transformMatrix(bounds, transform(transform), width, height))
        return path
    }

    /** Output-space bounds of everything [layer] paints. */
    private fun outputBounds(layer: DrawLayer, geometry: DrawGeometry): RectF {
        val width = geometry.sourceWidth.toFloat()
        val height = geometry.sourceHeight.toFloat()
        val side = minSide(geometry)
        val source = RectF()
        when (layer) {
            is DrawLayer.Stroke -> inkBounds(source, AnnotationShape.Freehand, layer.points, layer.strokeWidth, layer.transform, geometry)
            is DrawLayer.Shape -> inkBounds(source, shapeKind(layer.kind), layer.points, layer.strokeWidth, layer.transform, geometry)
            is DrawLayer.Redact -> {
                @Suppress("DEPRECATION")
                regionPath(layer.region, layer.transform, geometry).computeBounds(source, true)
            }
            is DrawLayer.Image -> {
                val radius = hypot(layer.widthFraction * width, layer.widthFraction * width / layer.aspectRatio) / 2f
                source.set(layer.centerX * width - radius, layer.centerY * height - radius, layer.centerX * width + radius, layer.centerY * height + radius)
            }
            is DrawLayer.Text -> {
                val lines = layer.text.lines()
                val radius = hypot(
                    (lines.maxOf { it.length }.coerceAtLeast(1)) * layer.sizeFraction * side * 0.75f,
                    lines.size * layer.sizeFraction * side * 1.3f,
                ) / 2f
                source.set(layer.centerX * width - radius, layer.centerY * height - radius, layer.centerX * width + radius, layer.centerY * height + radius)
            }
            is DrawLayer.Sticker -> {
                val radius = layer.sizeFraction * side
                source.set(layer.centerX * width - radius, layer.centerY * height - radius, layer.centerX * width + radius, layer.centerY * height + radius)
            }
        }
        val corners = floatArrayOf(
            source.left, source.top, source.right, source.top, source.right, source.bottom, source.left, source.bottom,
        )
        geometry.sourceToOutput.mapPoints(corners)
        val xs = corners.filterIndexed { index, _ -> index % 2 == 0 }
        val ys = corners.filterIndexed { index, _ -> index % 2 == 1 }
        return RectF(xs.min(), ys.min(), xs.max(), ys.max())
    }

    private fun inkBounds(
        out: RectF,
        shape: AnnotationShape,
        points: List<DrawPoint>,
        strokeWidth: Float,
        transform: DrawTransform,
        geometry: DrawGeometry,
    ) {
        val width = geometry.sourceWidth.toFloat()
        val height = geometry.sourceHeight.toFloat()
        val path = AnnotationGeometry.path(shape, points.map(::point), width, height)
        @Suppress("DEPRECATION")
        val bounds = RectF().also { path.computeBounds(it, true) }
        path.transform(AnnotationPainter.transformMatrix(bounds, transform(transform), width, height))
        @Suppress("DEPRECATION")
        path.computeBounds(out, true)
        // Half a stroke, scaled up by the layer's own scale; arrow heads reach 5 strokes from the tip.
        val reach = strokeWidth * minSide(geometry) * 5f * max(transform.scaleX, transform.scaleY)
        out.inset(-reach, -reach)
    }

    // endregion

    // region ink, images, text -------------------------------------------------------------------

    private fun drawSourceSpace(canvas: Canvas, layer: DrawLayer, geometry: DrawGeometry, loader: DrawBitmapLoader?) {
        val width = geometry.sourceWidth.toFloat()
        val height = geometry.sourceHeight.toFloat()
        val side = minSide(geometry)
        when (layer) {
            is DrawLayer.Stroke -> AnnotationPainter.drawSized(
                canvas, width, height, AnnotationShape.Freehand,
                // A one-point stroke is a dot: a zero-length segment with round caps.
                (if (layer.points.size == 1) layer.points + layer.points else layer.points).map(::point),
                AnnotationStyle(
                    appearance = if (layer.brush == DrawBrush.Highlighter) AnnotationAppearance.Highlighter else AnnotationAppearance.Pen,
                    colorArgb = layer.colorArgb, strokeWidth = layer.strokeWidth, opacity = layer.opacity,
                ),
                transform(layer.transform),
            )
            is DrawLayer.Shape -> AnnotationPainter.drawSized(
                canvas, width, height, shapeKind(layer.kind), layer.points.map(::point),
                AnnotationStyle(
                    colorArgb = layer.colorArgb, strokeWidth = layer.strokeWidth,
                    opacity = layer.opacity, filled = layer.filled,
                ),
                transform(layer.transform),
            )
            is DrawLayer.Image -> {
                val drawWidth = layer.widthFraction * width
                val drawHeight = drawWidth / layer.aspectRatio
                val scale = geometry.outputScale
                val bitmap = loader?.load(
                    layer.uri,
                    ceil(drawWidth * scale).toInt().coerceAtLeast(1),
                    ceil(drawHeight * scale).toInt().coerceAtLeast(1),
                ) ?: return
                canvas.save()
                canvas.translate(layer.centerX * width, layer.centerY * height)
                canvas.rotate(layer.rotationDegrees)
                canvas.drawBitmap(
                    bitmap, null, RectF(-drawWidth / 2f, -drawHeight / 2f, drawWidth / 2f, drawHeight / 2f),
                    Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { alpha = (layer.opacity * 255).roundToInt() },
                )
                canvas.restore()
            }
            is DrawLayer.Text -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = layer.colorArgb
                    textSize = layer.sizeFraction * side
                    textAlign = Paint.Align.CENTER
                    typeface = if (layer.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                }
                drawCenteredLines(canvas, layer.text, paint, layer.centerX * width, layer.centerY * height, layer.rotationDegrees)
            }
            is DrawLayer.Sticker -> {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = layer.sizeFraction * side
                    textAlign = Paint.Align.CENTER
                }
                drawCenteredLines(canvas, layer.emoji, paint, layer.centerX * width, layer.centerY * height, layer.rotationDegrees)
            }
            is DrawLayer.Redact -> Unit
        }
    }

    private fun drawCenteredLines(canvas: Canvas, text: String, paint: Paint, cx: Float, cy: Float, rotation: Float) {
        val metrics = paint.fontMetrics
        val lineHeight = metrics.descent - metrics.ascent
        val lines = text.lines()
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(rotation)
        val top = -lines.size * lineHeight / 2f
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, 0f, top + index * lineHeight - metrics.ascent, paint)
        }
        canvas.restore()
    }

    // endregion

    // region redaction ---------------------------------------------------------------------------

    private fun blurRadius(intensity: Float, minDimension: Int) = max(1f, (0.004f + 0.03f * intensity) * minDimension)

    /** Radius of each of the three box-blur passes that approximate a gaussian of [radius]. */
    private fun boxRadius(radius: Float) = max(1, (radius / 2f).roundToInt())

    private fun mosaicCell(intensity: Float, minDimension: Int) =
        max(2, ((0.01f + 0.05f * intensity) * minDimension).roundToInt())

    private fun redact(
        target: Bitmap,
        canvas: Canvas,
        layer: DrawLayer.Redact,
        geometry: DrawGeometry,
        toWindow: Matrix,
        window: Rect,
    ) {
        val clip = regionPath(layer.region, layer.transform, geometry).also { it.transform(toWindow) }
        val bounds = RectF()
        @Suppress("DEPRECATION")
        clip.computeBounds(bounds, true)
        val minDimension = min(geometry.outputWidth, geometry.outputHeight)
        val inner = Rect(
            bounds.left.toInt() - 1, bounds.top.toInt() - 1, ceil(bounds.right).toInt() + 1, ceil(bounds.bottom).toInt() + 1,
        )
        if (!inner.intersect(0, 0, target.width, target.height)) return
        val reach = when (layer.mode) {
            RedactMode.Blur -> 3 * boxRadius(blurRadius(layer.intensity, minDimension))
            RedactMode.Mosaic -> mosaicCell(layer.intensity, minDimension)
        }
        val input = Rect(inner.left - reach, inner.top - reach, inner.right + reach, inner.bottom + reach)
        input.intersect(0, 0, target.width, target.height)
        val pixels = IntArray(input.width() * input.height())
        target.getPixels(pixels, 0, input.width(), input.left, input.top, input.width(), input.height())
        when (layer.mode) {
            RedactMode.Blur -> PixelFilters.boxBlur(
                pixels, input.width(), input.height(), boxRadius(blurRadius(layer.intensity, minDimension)),
            )
            RedactMode.Mosaic -> PixelFilters.mosaic(
                pixels, input.width(), input.height(), mosaicCell(layer.intensity, minDimension),
                originX = window.left + input.left, originY = window.top + input.top,
            )
        }
        val filtered = Bitmap.createBitmap(pixels, input.width(), input.height(), Bitmap.Config.ARGB_8888)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(filtered, input.left.toFloat(), input.top.toFloat(), null)
        canvas.restore()
        filtered.recycle()
    }

    // endregion
}

/** Pure-Kotlin pixel filters on ARGB int arrays, so redaction needs no RenderScript or GPU. */
internal object PixelFilters {
    /** Three-pass separable box blur with clamp-to-edge sampling, in place. */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
        if (radius <= 0 || width == 0 || height == 0) return
        val scratch = IntArray(pixels.size)
        repeat(3) {
            boxPass(pixels, scratch, width, height, radius, horizontal = true)
            boxPass(scratch, pixels, width, height, radius, horizontal = false)
        }
    }

    private fun boxPass(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val window = 2 * radius + 1
        for (line in 0 until lines) {
            fun index(position: Int) = if (horizontal) line * width + position else position * width + line
            var a = 0; var r = 0; var g = 0; var b = 0
            for (offset in -radius..radius) {
                val pixel = src[index(offset.coerceIn(0, length - 1))]
                a += pixel ushr 24; r += (pixel shr 16) and 0xFF; g += (pixel shr 8) and 0xFF; b += pixel and 0xFF
            }
            for (position in 0 until length) {
                dst[index(position)] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val leaving = src[index((position - radius).coerceIn(0, length - 1))]
                val entering = src[index((position + radius + 1).coerceIn(0, length - 1))]
                a += (entering ushr 24) - (leaving ushr 24)
                r += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
                g += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
                b += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }

    /**
     * Replaces every cell of a [cell] px grid with its average colour, in place. The grid is anchored at global
     * output pixel (0, 0); ([originX], [originY]) is where this array's top-left sits in that space.
     */
    fun mosaic(pixels: IntArray, width: Int, height: Int, cell: Int, originX: Int = 0, originY: Int = 0) {
        require(cell >= 1)
        val firstX = Math.floorDiv(originX, cell) * cell - originX
        val firstY = Math.floorDiv(originY, cell) * cell - originY
        var cellTop = firstY
        while (cellTop < height) {
            var cellLeft = firstX
            while (cellLeft < width) {
                val x0 = max(cellLeft, 0); val x1 = min(cellLeft + cell, width)
                val y0 = max(cellTop, 0); val y1 = min(cellTop + cell, height)
                var a = 0L; var r = 0L; var g = 0L; var b = 0L
                for (y in y0 until y1) for (x in x0 until x1) {
                    val pixel = pixels[y * width + x]
                    a += pixel ushr 24; r += (pixel shr 16) and 0xFF; g += (pixel shr 8) and 0xFF; b += pixel and 0xFF
                }
                val count = ((x1 - x0) * (y1 - y0)).toLong()
                val average = ((a / count).toInt() shl 24) or ((r / count).toInt() shl 16) or
                    ((g / count).toInt() shl 8) or (b / count).toInt()
                for (y in y0 until y1) for (x in x0 until x1) pixels[y * width + x] = average
                cellLeft += cell
            }
            cellTop += cell
        }
    }
}
