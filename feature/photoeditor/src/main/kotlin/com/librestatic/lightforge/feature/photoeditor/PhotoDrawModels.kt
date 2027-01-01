package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.ui.geometry.Offset
import com.librestatic.lightforge.core.annotation.AnnotationPoint
import com.librestatic.lightforge.core.annotation.densifyEraserPath
import com.librestatic.lightforge.core.model.DrawBrush
import com.librestatic.lightforge.core.model.DrawLayer
import com.librestatic.lightforge.core.model.DrawPoint
import com.librestatic.lightforge.core.model.DrawShapeKind
import com.librestatic.lightforge.core.model.DrawTransform
import com.librestatic.lightforge.core.model.RedactMode
import com.librestatic.lightforge.core.model.RedactRegion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure logic of the Draw tab: tool and style state, layer construction, hit-testing and transform
 * math. Nothing here touches Android or Compose runtime state, so it is unit-tested on the JVM.
 *
 * Coordinates: layers are normalized (0..1) to the uncropped upright source; "px" below means pixels
 * of that source (W x H). Screen touches reach this code already mapped into source px by [PhotoDrawFrame].
 */

/** Every tool of the Draw tab, in carousel order. */
internal enum class PhotoDrawTool(val token: String) {
    Pen("pen"),
    Highlighter("highlighter"),
    Eraser("eraser"),
    Line("line"),
    Arrow("arrow"),
    Rectangle("rectangle"),
    Oval("oval"),
    BlurBrush("blur-brush"),
    PixelateBrush("pixelate-brush"),
    BlurRegion("blur-region"),
    PixelateRegion("pixelate-region"),
    Image("image"),
    Text("text"),
    Emoji("emoji"),
}

/** How a tool reacts to a finger on the photo. */
internal enum class PhotoDrawGesture {
    /** Records the whole path of the drag. */
    Freehand,

    /** Spans a shape or region between the touch-down and the current point. */
    Drag,

    /** Removes the layers the drag passes over. */
    Erase,

    /** Adds nothing by dragging; the finger selects and moves existing layers (text, emoji and images are inserted from the panel). */
    Place,
}

internal val PhotoDrawTool.gesture: PhotoDrawGesture
    get() = when (this) {
        PhotoDrawTool.Pen, PhotoDrawTool.Highlighter, PhotoDrawTool.BlurBrush, PhotoDrawTool.PixelateBrush ->
            PhotoDrawGesture.Freehand
        PhotoDrawTool.Line, PhotoDrawTool.Arrow, PhotoDrawTool.Rectangle, PhotoDrawTool.Oval,
        PhotoDrawTool.BlurRegion, PhotoDrawTool.PixelateRegion -> PhotoDrawGesture.Drag
        PhotoDrawTool.Eraser -> PhotoDrawGesture.Erase
        PhotoDrawTool.Image, PhotoDrawTool.Text, PhotoDrawTool.Emoji -> PhotoDrawGesture.Place
    }

internal val PhotoDrawTool.isRedact: Boolean
    get() = this == PhotoDrawTool.BlurBrush || this == PhotoDrawTool.PixelateBrush ||
        this == PhotoDrawTool.BlurRegion || this == PhotoDrawTool.PixelateRegion

/** Tools drawn as outlines whose stroke width the user sets. */
internal val PhotoDrawTool.hasStrokeWidth: Boolean
    get() = when (this) {
        PhotoDrawTool.Pen, PhotoDrawTool.Highlighter, PhotoDrawTool.Line, PhotoDrawTool.Arrow,
        PhotoDrawTool.Rectangle, PhotoDrawTool.Oval, PhotoDrawTool.BlurBrush, PhotoDrawTool.PixelateBrush -> true
        else -> false
    }

/** Tools that paint in a colour the user picks. */
internal val PhotoDrawTool.hasColor: Boolean
    get() = when (this) {
        PhotoDrawTool.Pen, PhotoDrawTool.Highlighter, PhotoDrawTool.Line, PhotoDrawTool.Arrow,
        PhotoDrawTool.Rectangle, PhotoDrawTool.Oval, PhotoDrawTool.Text -> true
        else -> false
    }

internal val PhotoDrawTool.hasOpacity: Boolean
    get() = when (this) {
        PhotoDrawTool.Pen, PhotoDrawTool.Highlighter, PhotoDrawTool.Line, PhotoDrawTool.Arrow,
        PhotoDrawTool.Rectangle, PhotoDrawTool.Oval -> true
        else -> false
    }

internal val PhotoDrawTool.canFill: Boolean get() = this == PhotoDrawTool.Rectangle || this == PhotoDrawTool.Oval

internal val PhotoDrawTool.isRegion: Boolean get() = this == PhotoDrawTool.BlurRegion || this == PhotoDrawTool.PixelateRegion

internal fun PhotoDrawTool.defaultStrokeWidth(): Float = when (this) {
    PhotoDrawTool.Highlighter -> 0.035f
    PhotoDrawTool.BlurBrush, PhotoDrawTool.PixelateBrush -> 0.05f
    else -> 0.012f
}

internal val DrawStrokeWidthRange = 0.003f..0.15f

/** The palette offered for ink and text: data colours, not theme roles. */
internal val PhotoDrawPalette: List<Int> = listOf(
    0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(), 0xFF34C759.toInt(),
    0xFF0A84FF.toInt(), 0xFFAF52DE.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(),
)

/** The stickers offered before the person has picked any; the full set is in the emoji picker. */
internal val PhotoDrawEmoji: List<String> = listOf(
    "😀", "😂", "😍", "😎", "🤩", "🥺",
    "😭", "😡", "👍", "👏", "🙏", "💪",
    "❤️", "🔥", "⭐", "✨", "🎉", "🌈",
    "☀️", "🌙", "🌸", "🍕", "🎂", "🐶",
    "🐱", "🦄", "💯", "✅", "❌", "❗",
    "📍", "👑",
)

internal const val MaxRecentEmoji = 24

/** [recent] with [emoji] moved to the front, most recent first, at most [MaxRecentEmoji] long. */
internal fun recentEmojiAfterPick(recent: List<String>, emoji: String): List<String> =
    (listOf(emoji) + recent.filter { it != emoji }).take(MaxRecentEmoji)

/** The stickers shown in the panel: the person's recent ones first, then the defaults they have not used. */
internal fun emojiShortlist(recent: List<String>): List<String> = (recent + PhotoDrawEmoji).distinct()

internal data class PhotoDrawStyle(
    val colorArgb: Int = PhotoDrawPalette.first(),
    val strokeWidth: Float = 0.012f,
    val opacity: Float = 1f,
    val intensity: Float = 0.55f,
    val regionOval: Boolean = false,
    val filled: Boolean = false,
) {
    init {
        require(strokeWidth in 0.001f..0.25f)
        require(opacity in 0f..1f)
        require(intensity in 0f..1f)
    }
}

/** What the Draw tab remembers between gestures: the active tool, its style and the selected layer. */
internal data class PhotoDrawState(
    val tool: PhotoDrawTool = PhotoDrawTool.Pen,
    val style: PhotoDrawStyle = PhotoDrawStyle(),
    val selectedId: String? = null,
) {
    /** Switching to a tool with another natural brush size also switches the width; the selection stays. */
    fun withTool(next: PhotoDrawTool): PhotoDrawState {
        if (next == tool) return this
        val width = if (next.defaultStrokeWidth() != tool.defaultStrokeWidth() && next.hasStrokeWidth) {
            next.defaultStrokeWidth()
        } else style.strokeWidth
        return copy(tool = next, style = style.copy(strokeWidth = width))
    }

    /** The selection, or null when that layer is gone (undo, erase). */
    fun selectedIn(layers: List<DrawLayer>): DrawLayer? = layers.firstOrNull { it.id == selectedId }
}

// region layer construction -------------------------------------------------------------------------

internal fun drawPointOf(source: Offset, width: Float, height: Float) =
    DrawPoint((source.x / width).coerceIn(0f, 1f), (source.y / height).coerceIn(0f, 1f))

/** Appends [next] unless it is closer than [minStep] px to the last point or the layer is full. */
internal fun appendDrawPoint(points: List<DrawPoint>, next: DrawPoint, width: Float, height: Float, minStep: Float): List<DrawPoint> {
    if (points.size >= DrawLayer.MaxPoints) return points
    val last = points.lastOrNull() ?: return listOf(next)
    return if (hypot((next.x - last.x) * width, (next.y - last.y) * height) < minStep) points else points + next
}

/** The layer a finished freehand drag makes, or null when the tool does not draw freehand. */
internal fun freehandLayer(tool: PhotoDrawTool, points: List<DrawPoint>, style: PhotoDrawStyle): DrawLayer? {
    if (points.isEmpty()) return null
    return when (tool) {
        PhotoDrawTool.Pen -> DrawLayer.Stroke(
            brush = DrawBrush.Pen, points = points, colorArgb = style.colorArgb,
            strokeWidth = style.strokeWidth, opacity = style.opacity,
        )
        PhotoDrawTool.Highlighter -> DrawLayer.Stroke(
            brush = DrawBrush.Highlighter, points = points, colorArgb = style.colorArgb,
            strokeWidth = style.strokeWidth, opacity = style.opacity,
        )
        PhotoDrawTool.BlurBrush -> DrawLayer.Redact(
            mode = RedactMode.Blur, region = RedactRegion.Brush(points, style.strokeWidth), intensity = style.intensity,
        )
        PhotoDrawTool.PixelateBrush -> DrawLayer.Redact(
            mode = RedactMode.Mosaic, region = RedactRegion.Brush(points, style.strokeWidth), intensity = style.intensity,
        )
        else -> null
    }
}

/** Shapes and regions smaller than this fraction of the shorter side are taps, not drags. */
internal const val MinDragSizeFraction = 0.012f

/** The layer a finished drag from [a] to [b] makes; null when the tool does not drag out shapes or the drag is a tap. */
internal fun dragLayer(tool: PhotoDrawTool, a: DrawPoint, b: DrawPoint, style: PhotoDrawStyle, width: Float, height: Float): DrawLayer? {
    if (tool.gesture != PhotoDrawGesture.Drag) return null
    if (hypot((b.x - a.x) * width, (b.y - a.y) * height) < MinDragSizeFraction * min(width, height)) return null
    fun shape(kind: DrawShapeKind) = DrawLayer.Shape(
        kind = kind, points = listOf(a, b), colorArgb = style.colorArgb, strokeWidth = style.strokeWidth,
        opacity = style.opacity, filled = style.filled && (kind == DrawShapeKind.Rectangle || kind == DrawShapeKind.Oval),
    )
    fun region() = if (style.regionOval) RedactRegion.Oval(a, b) else RedactRegion.Rect(a, b)
    return when (tool) {
        PhotoDrawTool.Line -> shape(DrawShapeKind.Line)
        PhotoDrawTool.Arrow -> shape(DrawShapeKind.Arrow)
        PhotoDrawTool.Rectangle -> shape(DrawShapeKind.Rectangle)
        PhotoDrawTool.Oval -> shape(DrawShapeKind.Oval)
        PhotoDrawTool.BlurRegion -> DrawLayer.Redact(mode = RedactMode.Blur, region = region(), intensity = style.intensity)
        PhotoDrawTool.PixelateRegion -> DrawLayer.Redact(mode = RedactMode.Mosaic, region = region(), intensity = style.intensity)
        else -> null
    }
}

/** A text layer centred on [center] (normalized); blank text makes none. */
internal fun textLayer(text: String, style: PhotoDrawStyle, center: DrawPoint, sizeFraction: Float = 0.1f): DrawLayer.Text? {
    val trimmed = text.trim('\n', ' ').take(DrawLayer.MaxTextLength)
    if (trimmed.isEmpty()) return null
    return DrawLayer.Text(text = trimmed, colorArgb = style.colorArgb, sizeFraction = sizeFraction, centerX = center.x, centerY = center.y)
}

/** Layers that sit on a centre: the ones a new insertion should not hide exactly. */
internal fun DrawLayer.placedCenter(): DrawPoint? = when (this) {
    is DrawLayer.Sticker -> DrawPoint(centerX, centerY)
    is DrawLayer.Text -> DrawPoint(centerX, centerY)
    is DrawLayer.Image -> DrawPoint(centerX, centerY)
    else -> null
}

/**
 * [center], moved diagonally by [step] for each placed layer already sitting there, so a second sticker
 * does not land exactly on the first. Wraps back toward the top-left within the image, never leaving it.
 */
internal fun cascadedCenter(center: DrawPoint, layers: List<DrawLayer>, step: Float = 0.05f): DrawPoint {
    val taken = layers.mapNotNull { it.placedCenter() }
    var candidate = center
    var tries = 0
    while (tries < 40 && taken.any { abs(it.x - candidate.x) < 0.005f && abs(it.y - candidate.y) < 0.005f }) {
        var x = candidate.x + step
        var y = candidate.y + step
        if (x > 0.9f || y > 0.9f) {
            x -= 0.4f
            y -= 0.4f
        }
        candidate = DrawPoint(x.coerceIn(0.1f, 0.9f), y.coerceIn(0.1f, 0.9f))
        tries++
    }
    return candidate
}

internal fun stickerLayer(emoji: String, center: DrawPoint, sizeFraction: Float = 0.14f) =
    DrawLayer.Sticker(emoji = emoji.take(DrawLayer.MaxEmojiLength), centerX = center.x, centerY = center.y, sizeFraction = sizeFraction)

/** An image layer that fits within [maxFraction] of the source's width and of its height. */
internal fun imageLayer(
    uri: String,
    imageWidth: Int,
    imageHeight: Int,
    center: DrawPoint,
    sourceWidth: Float,
    sourceHeight: Float,
    maxFraction: Float = 0.5f,
): DrawLayer.Image? {
    if (imageWidth <= 0 || imageHeight <= 0 || uri.isBlank() || sourceWidth <= 0f || sourceHeight <= 0f) return null
    val aspect = (imageWidth.toFloat() / imageHeight).coerceIn(0.02f, 50f)
    // Width as a fraction of the source width; the height it implies must also stay within maxFraction.
    val byHeight = maxFraction * sourceHeight * aspect / sourceWidth
    return DrawLayer.Image(
        uri = uri, centerX = center.x, centerY = center.y,
        widthFraction = min(maxFraction, byHeight).coerceIn(0.005f, 4f), aspectRatio = aspect,
    )
}

/** Restyles [layer] with the colour, width, opacity and intensity of [style]; fields a layer lacks are left alone. */
internal fun restyle(layer: DrawLayer, style: PhotoDrawStyle): DrawLayer = when (layer) {
    is DrawLayer.Stroke -> layer.copy(colorArgb = style.colorArgb, strokeWidth = style.strokeWidth, opacity = style.opacity)
    is DrawLayer.Shape -> layer.copy(
        colorArgb = style.colorArgb, strokeWidth = style.strokeWidth, opacity = style.opacity,
        filled = style.filled && (layer.kind == DrawShapeKind.Rectangle || layer.kind == DrawShapeKind.Oval),
    )
    is DrawLayer.Redact -> layer.copy(
        intensity = style.intensity,
        region = (layer.region as? RedactRegion.Brush)?.copy(strokeWidth = style.strokeWidth) ?: layer.region,
    )
    is DrawLayer.Text -> layer.copy(colorArgb = style.colorArgb)
    is DrawLayer.Image -> layer.copy(opacity = style.opacity)
    is DrawLayer.Sticker -> layer
}

/** The style that describes [layer], so the panel controls follow the selection. */
internal fun styleOf(layer: DrawLayer, base: PhotoDrawStyle): PhotoDrawStyle = when (layer) {
    is DrawLayer.Stroke -> base.copy(colorArgb = layer.colorArgb, strokeWidth = layer.strokeWidth, opacity = layer.opacity)
    is DrawLayer.Shape -> base.copy(
        colorArgb = layer.colorArgb, strokeWidth = layer.strokeWidth, opacity = layer.opacity, filled = layer.filled,
    )
    is DrawLayer.Redact -> base.copy(
        intensity = layer.intensity,
        strokeWidth = (layer.region as? RedactRegion.Brush)?.strokeWidth ?: base.strokeWidth,
    )
    is DrawLayer.Text -> base.copy(colorArgb = layer.colorArgb)
    is DrawLayer.Image -> base.copy(opacity = layer.opacity)
    is DrawLayer.Sticker -> base
}

// endregion

// region boxes and hit-testing ----------------------------------------------------------------------

/** An oriented rectangle in source px: its [center], half extents and clockwise [rotationDegrees]. */
internal data class DrawBox(val center: Offset, val halfWidth: Float, val halfHeight: Float, val rotationDegrees: Float) {
    /** Top-left, top-right, bottom-right and bottom-left corners as the layer is authored, then rotated. */
    fun corners(): List<Offset> = listOf(
        local(-halfWidth, -halfHeight), local(halfWidth, -halfHeight), local(halfWidth, halfHeight), local(-halfWidth, halfHeight),
    )

    private fun local(x: Float, y: Float): Offset {
        val radians = rotationDegrees * PI.toFloat() / 180f
        val c = cos(radians)
        val s = sin(radians)
        return Offset(center.x + x * c - y * s, center.y + x * s + y * c)
    }

    /** True when [point] lies within [pad] px of the rectangle. */
    fun contains(point: Offset, pad: Float): Boolean {
        val local = unrotate(point.x - center.x, point.y - center.y, rotationDegrees)
        return abs(local.x) <= halfWidth + pad && abs(local.y) <= halfHeight + pad
    }
}

private fun unrotate(dx: Float, dy: Float, degrees: Float): Offset {
    val radians = -degrees * PI.toFloat() / 180f
    val c = cos(radians)
    val s = sin(radians)
    return Offset(dx * c - dy * s, dx * s + dy * c)
}

private fun List<DrawPoint>.px(width: Float, height: Float) = map { Offset(it.x * width, it.y * height) }

private fun layerTransform(layer: DrawLayer): DrawTransform? = when (layer) {
    is DrawLayer.Stroke -> layer.transform
    is DrawLayer.Shape -> layer.transform
    is DrawLayer.Redact -> layer.transform
    else -> null
}

/** The points a stroke, shape or redact region is authored from, in source px, before the layer's transform. */
private fun authoredPoints(layer: DrawLayer, width: Float, height: Float): List<Offset> = when (layer) {
    is DrawLayer.Stroke -> layer.points.px(width, height)
    is DrawLayer.Shape -> layer.points.px(width, height)
    is DrawLayer.Redact -> when (val region = layer.region) {
        is RedactRegion.Brush -> region.points.px(width, height)
        is RedactRegion.Rect -> listOf(region.a, region.b).px(width, height)
        is RedactRegion.Oval -> listOf(region.a, region.b).px(width, height)
    }
    else -> emptyList()
}

private fun inkHalfStroke(layer: DrawLayer, side: Float): Float = when (layer) {
    is DrawLayer.Stroke -> layer.strokeWidth * side / 2f
    is DrawLayer.Shape -> layer.strokeWidth * side / 2f
    is DrawLayer.Redact -> ((layer.region as? RedactRegion.Brush)?.strokeWidth ?: 0f) * side / 2f
    else -> 0f
}

/** The box a selected [layer] is outlined and hit with, in source px. */
internal fun layerBox(layer: DrawLayer, width: Float, height: Float): DrawBox {
    val side = min(width, height)
    return when (layer) {
        is DrawLayer.Image -> {
            val w = layer.widthFraction * width
            DrawBox(Offset(layer.centerX * width, layer.centerY * height), w / 2f, w / layer.aspectRatio / 2f, layer.rotationDegrees)
        }
        is DrawLayer.Text -> {
            val lines = layer.text.lines()
            val em = layer.sizeFraction * side
            DrawBox(
                Offset(layer.centerX * width, layer.centerY * height),
                max(1, lines.maxOf { it.length }) * em * 0.34f,
                lines.size * em * 1.2f / 2f,
                layer.rotationDegrees,
            )
        }
        is DrawLayer.Sticker -> {
            val em = layer.sizeFraction * side
            val glyphs = max(1, layer.emoji.codePointCount(0, layer.emoji.length))
            DrawBox(Offset(layer.centerX * width, layer.centerY * height), glyphs * em * 0.55f, em * 0.6f, layer.rotationDegrees)
        }
        else -> {
            val points = authoredPoints(layer, width, height)
            val transform = layerTransform(layer) ?: DrawTransform.Identity
            val reach = inkHalfStroke(layer, side)
            val left = points.minOf { it.x }
            val right = points.maxOf { it.x }
            val top = points.minOf { it.y }
            val bottom = points.maxOf { it.y }
            DrawBox(
                Offset((left + right) / 2f + transform.translationX * width, (top + bottom) / 2f + transform.translationY * height),
                ((right - left) / 2f + reach) * transform.scaleX,
                ((bottom - top) / 2f + reach) * transform.scaleY,
                transform.rotationDegrees,
            )
        }
    }
}

private fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared <= 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}

private fun distanceToPolyline(p: Offset, points: List<Offset>): Float {
    if (points.size == 1) return hypot(p.x - points[0].x, p.y - points[0].y)
    var best = Float.MAX_VALUE
    for (index in 1 until points.size) best = min(best, distanceToSegment(p, points[index - 1], points[index]))
    return best
}

/** [point] in the layer's authored space: the inverse of "scale then rotate about the bounds centre, then translate". */
private fun toAuthored(layer: DrawLayer, point: Offset, width: Float, height: Float): Offset {
    val transform = layerTransform(layer) ?: return point
    if (transform.isIdentity) return point
    val points = authoredPoints(layer, width, height)
    val centerX = (points.minOf { it.x } + points.maxOf { it.x }) / 2f
    val centerY = (points.minOf { it.y } + points.maxOf { it.y }) / 2f
    val local = unrotate(point.x - centerX - transform.translationX * width, point.y - centerY - transform.translationY * height, transform.rotationDegrees)
    return Offset(centerX + local.x / transform.scaleX, centerY + local.y / transform.scaleY)
}

/** Whether a touch at [point] (source px) lands on [layer], with [slop] px of tolerance around thin ink. */
internal fun hitsLayer(layer: DrawLayer, point: Offset, width: Float, height: Float, slop: Float): Boolean {
    val side = min(width, height)
    return when (layer) {
        is DrawLayer.Image, is DrawLayer.Text, is DrawLayer.Sticker -> layerBox(layer, width, height).contains(point, slop)
        else -> {
            val q = toAuthored(layer, point, width, height)
            val points = authoredPoints(layer, width, height)
            val scale = layerTransform(layer)?.let { min(it.scaleX, it.scaleY) } ?: 1f
            val tolerance = inkHalfStroke(layer, side) + slop / scale
            when (layer) {
                is DrawLayer.Stroke -> distanceToPolyline(q, points) <= tolerance
                is DrawLayer.Shape -> hitsShape(layer, q, points, tolerance)
                is DrawLayer.Redact -> when (layer.region) {
                    is RedactRegion.Brush -> distanceToPolyline(q, points) <= tolerance
                    is RedactRegion.Rect -> insideRect(q, points, slop / scale)
                    is RedactRegion.Oval -> insideOval(q, points, slop / scale)
                }
            }
        }
    }
}

private fun insideRect(q: Offset, points: List<Offset>, pad: Float): Boolean {
    val a = points.first()
    val b = points.last()
    return q.x >= min(a.x, b.x) - pad && q.x <= max(a.x, b.x) + pad && q.y >= min(a.y, b.y) - pad && q.y <= max(a.y, b.y) + pad
}

private fun insideOval(q: Offset, points: List<Offset>, pad: Float): Boolean {
    val a = points.first()
    val b = points.last()
    val rx = abs(b.x - a.x) / 2f + pad
    val ry = abs(b.y - a.y) / 2f + pad
    if (rx <= 0f || ry <= 0f) return false
    val nx = (q.x - (a.x + b.x) / 2f) / rx
    val ny = (q.y - (a.y + b.y) / 2f) / ry
    return nx * nx + ny * ny <= 1f
}

private fun hitsShape(layer: DrawLayer.Shape, q: Offset, points: List<Offset>, tolerance: Float): Boolean {
    val a = points.first()
    val b = points.last()
    return when (layer.kind) {
        DrawShapeKind.Line, DrawShapeKind.Arrow -> distanceToSegment(q, a, b) <= tolerance
        DrawShapeKind.Rectangle -> {
            if (layer.filled) insideRect(q, points, tolerance) else {
                val corners = listOf(Offset(a.x, a.y), Offset(b.x, a.y), Offset(b.x, b.y), Offset(a.x, b.y), Offset(a.x, a.y))
                distanceToPolyline(q, corners) <= tolerance
            }
        }
        DrawShapeKind.Oval -> {
            if (layer.filled) insideOval(q, points, tolerance) else {
                val rx = abs(b.x - a.x) / 2f
                val ry = abs(b.y - a.y) / 2f
                val nx = (q.x - (a.x + b.x) / 2f) / max(rx, 1f)
                val ny = (q.y - (a.y + b.y) / 2f) / max(ry, 1f)
                // Distance to the outline, approximated by the radial gap scaled with the smaller radius.
                abs(sqrt(nx * nx + ny * ny) - 1f) * min(max(rx, 1f), max(ry, 1f)) <= tolerance
            }
        }
    }
}

/** The topmost layer under [point], or null. */
internal fun topLayerAt(layers: List<DrawLayer>, point: Offset, width: Float, height: Float, slop: Float): DrawLayer? =
    layers.lastOrNull { hitsLayer(it, point, width, height, slop) }

/**
 * Ids of the layers a stroke eraser drag over [path] (normalized points) touches. The path is densified with the
 * shared [densifyEraserPath] so a fast swipe cannot skip over thin ink; [radius] is the eraser reach in px.
 */
internal fun layersTouchedByPath(layers: List<DrawLayer>, path: List<DrawPoint>, width: Float, height: Float, radius: Float): Set<String> {
    if (path.isEmpty() || layers.isEmpty()) return emptySet()
    val dense = densifyEraserPath(path.map { AnnotationPoint(it.x, it.y) })
    val hit = LinkedHashSet<String>()
    dense.forEach { point ->
        val at = Offset(point.x * width, point.y * height)
        // One touch reaches every layer stacked under it, so a swipe clears overlapping ink together.
        layers.filter { it.id !in hit && hitsLayer(it, at, width, height, radius) }.forEach { hit += it.id }
    }
    return hit
}

// endregion

// region transforms ---------------------------------------------------------------------------------

private fun DrawTransform.scaledBy(factor: Float) = copy(
    scaleX = (scaleX * factor).coerceIn(0.05f, 20f),
    scaleY = (scaleY * factor).coerceIn(0.05f, 20f),
)

/** Moves [layer] by ([dx], [dy]) in normalized source units. */
internal fun DrawLayer.moved(dx: Float, dy: Float): DrawLayer = when (this) {
    is DrawLayer.Stroke -> copy(transform = transform.copy(translationX = transform.translationX + dx, translationY = transform.translationY + dy))
    is DrawLayer.Shape -> copy(transform = transform.copy(translationX = transform.translationX + dx, translationY = transform.translationY + dy))
    is DrawLayer.Redact -> copy(transform = transform.copy(translationX = transform.translationX + dx, translationY = transform.translationY + dy))
    is DrawLayer.Image -> copy(centerX = (centerX + dx).coerceIn(-1f, 2f), centerY = (centerY + dy).coerceIn(-1f, 2f))
    is DrawLayer.Text -> copy(centerX = (centerX + dx).coerceIn(-1f, 2f), centerY = (centerY + dy).coerceIn(-1f, 2f))
    is DrawLayer.Sticker -> copy(centerX = (centerX + dx).coerceIn(-1f, 2f), centerY = (centerY + dy).coerceIn(-1f, 2f))
}

/** Scales [layer] by [factor] and turns it by [degrees] about its own centre. */
internal fun DrawLayer.scaledAndRotated(factor: Float, degrees: Float): DrawLayer = when (this) {
    is DrawLayer.Stroke -> copy(transform = transform.scaledBy(factor).copy(rotationDegrees = transform.rotationDegrees + degrees))
    is DrawLayer.Shape -> copy(transform = transform.scaledBy(factor).copy(rotationDegrees = transform.rotationDegrees + degrees))
    is DrawLayer.Redact -> copy(transform = transform.scaledBy(factor).copy(rotationDegrees = transform.rotationDegrees + degrees))
    is DrawLayer.Image -> copy(widthFraction = (widthFraction * factor).coerceIn(0.005f, 4f), rotationDegrees = rotationDegrees + degrees)
    is DrawLayer.Text -> copy(sizeFraction = (sizeFraction * factor).coerceIn(0.005f, 1f), rotationDegrees = rotationDegrees + degrees)
    is DrawLayer.Sticker -> copy(sizeFraction = (sizeFraction * factor).coerceIn(0.01f, 2f), rotationDegrees = rotationDegrees + degrees)
}

/**
 * The layer after the scale/rotate handle moved from [start] to [current] (source px), measured against the box
 * [center]: the distance ratio scales and the angle difference turns. Applied to the layer as it was when the drag began.
 */
internal fun DrawLayer.dragHandle(center: Offset, start: Offset, current: Offset): DrawLayer {
    val startDistance = hypot(start.x - center.x, start.y - center.y)
    val currentDistance = hypot(current.x - center.x, current.y - center.y)
    if (startDistance < 1e-3f) return this
    val factor = (currentDistance / startDistance).coerceIn(0.05f, 20f)
    var degrees = (atan2(current.y - center.y, current.x - center.x) - atan2(start.y - center.y, start.x - center.x)) * 180f / PI.toFloat()
    while (degrees > 180f) degrees -= 360f
    while (degrees < -180f) degrees += 360f
    return scaledAndRotated(factor, degrees)
}

/** The layers with [replacement] in the place of the one with the same id. */
internal fun List<DrawLayer>.replacing(replacement: DrawLayer): List<DrawLayer> =
    map { if (it.id == replacement.id) replacement else it }

/** Whether layers can still be added to [layers]. */
internal fun canAddLayer(layers: List<DrawLayer>) = layers.size < DrawLayer.MaxLayers

// endregion

// region screen mapping -----------------------------------------------------------------------------

/**
 * Maps between the displayed edited image and the upright source the layers live in, through the recipe's
 * geometry (crop, rotate, flip, straighten, perspective). [matrix] is the row-major 3x3 source-to-output
 * matrix in the layout of `android.graphics.Matrix.getValues`; the output is [outputWidth] x [outputHeight] px.
 */
internal class PhotoDrawFrame(
    val sourceWidth: Float,
    val sourceHeight: Float,
    val outputWidth: Float,
    val outputHeight: Float,
    matrix: FloatArray,
) {
    private val forward: FloatArray = matrix.copyOf(9)
    private val inverse: FloatArray? = invert(forward)

    /** [fraction] (0..1 across the displayed image) as source px, or null if the matrix cannot be inverted there. */
    fun toSource(fraction: Offset): Offset? {
        val inv = inverse ?: return null
        return apply(inv, fraction.x * outputWidth, fraction.y * outputHeight)
    }

    /** A source px point as a fraction across the displayed image. */
    fun toFraction(source: Offset): Offset {
        val out = apply(forward, source.x, source.y) ?: return Offset.Zero
        return Offset(out.x / outputWidth, out.y / outputHeight)
    }

    private fun apply(m: FloatArray, x: Float, y: Float): Offset? {
        val w = m[6] * x + m[7] * y + m[8]
        if (abs(w) < 1e-9f) return null
        return Offset((m[0] * x + m[1] * y + m[2]) / w, (m[3] * x + m[4] * y + m[5]) / w)
    }

    private fun invert(m: FloatArray): FloatArray? {
        val a = m[0]; val b = m[1]; val c = m[2]
        val d = m[3]; val e = m[4]; val f = m[5]
        val g = m[6]; val h = m[7]; val i = m[8]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        if (abs(det) < 1e-12f) return null
        return floatArrayOf(
            (e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det,
            (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
            (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det,
        )
    }
}

// endregion
