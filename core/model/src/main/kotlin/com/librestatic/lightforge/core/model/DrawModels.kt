package com.librestatic.lightforge.core.model

import java.util.UUID

/**
 * Pure data for the photo editor's Draw layers, stored inside [EditOperation.Draw].
 *
 * This lives in `core/model` (a plain JVM module, so it cannot depend on the Android `core/annotation`
 * library). The renderer in `core/editing-image` maps these types onto the shared annotation painter.
 *
 * Coordinate space: every point is normalized (0..1, y down, slightly outside tolerated) to the
 * UNCROPPED UPRIGHT source image, that is the EXIF-corrected photo before any recipe operation. Layers therefore follow
 * Crop, Rotate, Flip, Straighten and Perspective. Sizes are fractions of the source's shorter side
 * (strokes, text, stickers) or of its width (images).
 */
data class DrawPoint(val x: Float, val y: Float) : java.io.Serializable {
    init {
        require(x.isFinite() && y.isFinite())
        require(x in -1f..2f && y in -1f..2f)
    }
}

/** A transform relative to the layer's authored geometry; translation is in normalized source units. */
data class DrawTransform(
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDegrees: Float = 0f,
) : java.io.Serializable {
    init {
        require(listOf(translationX, translationY, scaleX, scaleY, rotationDegrees).all(Float::isFinite))
        require(scaleX in 0.05f..20f && scaleY in 0.05f..20f)
    }

    val isIdentity: Boolean get() = this == Identity

    companion object { val Identity = DrawTransform() }
}

enum class DrawBrush { Pen, Highlighter }

enum class DrawShapeKind { Line, Arrow, Rectangle, Oval }

enum class RedactMode { Blur, Mosaic }

/** The area a [DrawLayer.Redact] hides. */
sealed interface RedactRegion : java.io.Serializable {
    /** A brushed path; [strokeWidth] is a fraction of the shorter source side. */
    data class Brush(val points: List<DrawPoint>, val strokeWidth: Float) : RedactRegion {
        init {
            require(points.isNotEmpty() && points.size <= DrawLayer.MaxPoints)
            require(strokeWidth in 0.001f..0.25f)
        }
    }

    /** An axis-aligned rectangle spanned by two opposite corners. */
    data class Rect(val a: DrawPoint, val b: DrawPoint) : RedactRegion

    /** The ellipse inscribed in the rectangle spanned by two opposite corners. */
    data class Oval(val a: DrawPoint, val b: DrawPoint) : RedactRegion
}

sealed interface DrawLayer : java.io.Serializable {
    val id: String

    /** A freehand pen or highlighter stroke. */
    data class Stroke(
        override val id: String = newId(),
        val brush: DrawBrush,
        val points: List<DrawPoint>,
        val colorArgb: Int,
        val strokeWidth: Float = 0.012f,
        val opacity: Float = 1f,
        val transform: DrawTransform = DrawTransform.Identity,
    ) : DrawLayer {
        init {
            require(points.isNotEmpty() && points.size <= MaxPoints)
            require(strokeWidth in 0.001f..0.25f)
            require(opacity in 0f..1f)
        }
    }

    /** A line, arrow, rectangle or oval dragged between its first and last [points] (at least two). */
    data class Shape(
        override val id: String = newId(),
        val kind: DrawShapeKind,
        val points: List<DrawPoint>,
        val colorArgb: Int,
        val strokeWidth: Float = 0.012f,
        val opacity: Float = 1f,
        val filled: Boolean = false,
        val transform: DrawTransform = DrawTransform.Identity,
    ) : DrawLayer {
        init {
            require(points.size in 2..MaxPoints)
            require(strokeWidth in 0.001f..0.25f)
            require(opacity in 0f..1f)
        }
    }

    /** Blurs or pixelates the graded pixels under [region]; [intensity] 0..1 scales radius or cell size. */
    data class Redact(
        override val id: String = newId(),
        val mode: RedactMode,
        val region: RedactRegion,
        val intensity: Float = 0.55f,
        val transform: DrawTransform = DrawTransform.Identity,
    ) : DrawLayer {
        init { require(intensity in 0f..1f) }
    }

    /**
     * An inserted picture, centred on ([centerX], [centerY]). [uri] is opaque to the model; the renderer
     * resolves it through a bitmap loader. [widthFraction] is the drawn width relative to the source
     * width and [aspectRatio] (width / height) fixes the height.
     */
    data class Image(
        override val id: String = newId(),
        val uri: String,
        val centerX: Float,
        val centerY: Float,
        val widthFraction: Float,
        val aspectRatio: Float,
        val rotationDegrees: Float = 0f,
        val opacity: Float = 1f,
    ) : DrawLayer {
        init {
            require(uri.isNotBlank() && uri.length <= MaxUriLength)
            require(centerX.isFinite() && centerY.isFinite() && centerX in -1f..2f && centerY in -1f..2f)
            require(widthFraction in 0.005f..4f)
            require(aspectRatio in 0.02f..50f)
            require(rotationDegrees.isFinite())
            require(opacity in 0f..1f)
        }
    }

    /** Text centred on ([centerX], [centerY]); [sizeFraction] is the line height relative to the shorter source side. */
    data class Text(
        override val id: String = newId(),
        val text: String,
        val colorArgb: Int,
        val sizeFraction: Float = 0.06f,
        val centerX: Float,
        val centerY: Float,
        val rotationDegrees: Float = 0f,
        val bold: Boolean = true,
    ) : DrawLayer {
        init {
            require(text.isNotEmpty() && text.length <= MaxTextLength)
            require(sizeFraction in 0.005f..1f)
            require(centerX.isFinite() && centerY.isFinite() && centerX in -1f..2f && centerY in -1f..2f)
            require(rotationDegrees.isFinite())
        }
    }

    /** An emoji sticker centred on ([centerX], [centerY]); [sizeFraction] relative to the shorter source side. */
    data class Sticker(
        override val id: String = newId(),
        val emoji: String,
        val centerX: Float,
        val centerY: Float,
        val sizeFraction: Float = 0.12f,
        val rotationDegrees: Float = 0f,
    ) : DrawLayer {
        init {
            require(emoji.isNotEmpty() && emoji.length <= MaxEmojiLength)
            require(centerX.isFinite() && centerY.isFinite() && centerX in -1f..2f && centerY in -1f..2f)
            require(sizeFraction in 0.01f..2f)
            require(rotationDegrees.isFinite())
        }
    }

    companion object {
        const val MaxLayers = 256
        const val MaxPoints = 20_000
        const val MaxTextLength = 500
        const val MaxEmojiLength = 32
        const val MaxUriLength = 2_048

        fun newId(): String = UUID.randomUUID().toString()
    }
}

internal object DrawLayerCodec {
    private const val Version = 1
    private const val TagStroke = 1
    private const val TagShape = 2
    private const val TagRedact = 3
    private const val TagImage = 4
    private const val TagText = 5
    private const val TagSticker = 6
    private const val RegionBrush = 1
    private const val RegionRect = 2
    private const val RegionOval = 3

    /** URL-safe Base64 of a versioned binary form, so the value never contains the recipe separator. */
    fun encode(layers: List<DrawLayer>): String {
        require(layers.size <= DrawLayer.MaxLayers)
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).use { out ->
            out.writeInt(Version)
            out.writeInt(layers.size)
            layers.forEach { layer ->
                when (layer) {
                    is DrawLayer.Stroke -> {
                        out.writeByte(TagStroke); out.writeUTF(layer.id)
                        out.writeUTF(layer.brush.name)
                        out.writePoints(layer.points)
                        out.writeInt(layer.colorArgb); out.writeFloat(layer.strokeWidth); out.writeFloat(layer.opacity)
                        out.writeTransform(layer.transform)
                    }
                    is DrawLayer.Shape -> {
                        out.writeByte(TagShape); out.writeUTF(layer.id)
                        out.writeUTF(layer.kind.name)
                        out.writePoints(layer.points)
                        out.writeInt(layer.colorArgb); out.writeFloat(layer.strokeWidth); out.writeFloat(layer.opacity)
                        out.writeBoolean(layer.filled)
                        out.writeTransform(layer.transform)
                    }
                    is DrawLayer.Redact -> {
                        out.writeByte(TagRedact); out.writeUTF(layer.id)
                        out.writeUTF(layer.mode.name); out.writeFloat(layer.intensity)
                        when (val region = layer.region) {
                            is RedactRegion.Brush -> {
                                out.writeByte(RegionBrush); out.writePoints(region.points); out.writeFloat(region.strokeWidth)
                            }
                            is RedactRegion.Rect -> {
                                out.writeByte(RegionRect); out.writePoint(region.a); out.writePoint(region.b)
                            }
                            is RedactRegion.Oval -> {
                                out.writeByte(RegionOval); out.writePoint(region.a); out.writePoint(region.b)
                            }
                        }
                        out.writeTransform(layer.transform)
                    }
                    is DrawLayer.Image -> {
                        out.writeByte(TagImage); out.writeUTF(layer.id)
                        out.writeUTF(layer.uri)
                        out.writeFloat(layer.centerX); out.writeFloat(layer.centerY)
                        out.writeFloat(layer.widthFraction); out.writeFloat(layer.aspectRatio)
                        out.writeFloat(layer.rotationDegrees); out.writeFloat(layer.opacity)
                    }
                    is DrawLayer.Text -> {
                        out.writeByte(TagText); out.writeUTF(layer.id)
                        out.writeUTF(layer.text)
                        out.writeInt(layer.colorArgb); out.writeFloat(layer.sizeFraction)
                        out.writeFloat(layer.centerX); out.writeFloat(layer.centerY)
                        out.writeFloat(layer.rotationDegrees); out.writeBoolean(layer.bold)
                    }
                    is DrawLayer.Sticker -> {
                        out.writeByte(TagSticker); out.writeUTF(layer.id)
                        out.writeUTF(layer.emoji)
                        out.writeFloat(layer.centerX); out.writeFloat(layer.centerY)
                        out.writeFloat(layer.sizeFraction); out.writeFloat(layer.rotationDegrees)
                    }
                }
            }
        }
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray())
    }

    fun decode(encoded: String): List<DrawLayer> = java.io.DataInputStream(
        java.io.ByteArrayInputStream(java.util.Base64.getUrlDecoder().decode(encoded)),
    ).use { input ->
        require(input.readInt() == Version) { "Unsupported draw recipe version" }
        val count = input.readInt().also { require(it in 0..DrawLayer.MaxLayers) }
        List(count) {
            val tag = input.readUnsignedByte()
            val id = input.readUTF()
            when (tag) {
                TagStroke -> DrawLayer.Stroke(
                    id = id,
                    brush = DrawBrush.valueOf(input.readUTF()),
                    points = input.readPoints(),
                    colorArgb = input.readInt(),
                    strokeWidth = input.readFloat(),
                    opacity = input.readFloat(),
                    transform = input.readTransform(),
                )
                TagShape -> DrawLayer.Shape(
                    id = id,
                    kind = DrawShapeKind.valueOf(input.readUTF()),
                    points = input.readPoints(),
                    colorArgb = input.readInt(),
                    strokeWidth = input.readFloat(),
                    opacity = input.readFloat(),
                    filled = input.readBoolean(),
                    transform = input.readTransform(),
                )
                TagRedact -> {
                    val mode = RedactMode.valueOf(input.readUTF())
                    val intensity = input.readFloat()
                    val region = when (input.readUnsignedByte()) {
                        RegionBrush -> RedactRegion.Brush(input.readPoints(), input.readFloat())
                        RegionRect -> RedactRegion.Rect(input.readPoint(), input.readPoint())
                        RegionOval -> RedactRegion.Oval(input.readPoint(), input.readPoint())
                        else -> error("Unknown redact region")
                    }
                    DrawLayer.Redact(id, mode, region, intensity, input.readTransform())
                }
                TagImage -> DrawLayer.Image(
                    id = id, uri = input.readUTF(),
                    centerX = input.readFloat(), centerY = input.readFloat(),
                    widthFraction = input.readFloat(), aspectRatio = input.readFloat(),
                    rotationDegrees = input.readFloat(), opacity = input.readFloat(),
                )
                TagText -> DrawLayer.Text(
                    id = id, text = input.readUTF(), colorArgb = input.readInt(), sizeFraction = input.readFloat(),
                    centerX = input.readFloat(), centerY = input.readFloat(),
                    rotationDegrees = input.readFloat(), bold = input.readBoolean(),
                )
                TagSticker -> DrawLayer.Sticker(
                    id = id, emoji = input.readUTF(),
                    centerX = input.readFloat(), centerY = input.readFloat(),
                    sizeFraction = input.readFloat(), rotationDegrees = input.readFloat(),
                )
                else -> error("Unknown draw layer tag $tag")
            }
        }
    }
}

private fun java.io.DataOutputStream.writePoint(point: DrawPoint) {
    writeFloat(point.x); writeFloat(point.y)
}

private fun java.io.DataOutputStream.writePoints(points: List<DrawPoint>) {
    writeInt(points.size)
    points.forEach { writePoint(it) }
}

private fun java.io.DataOutputStream.writeTransform(t: DrawTransform) {
    writeFloat(t.translationX); writeFloat(t.translationY)
    writeFloat(t.scaleX); writeFloat(t.scaleY); writeFloat(t.rotationDegrees)
}

private fun java.io.DataInputStream.readPoint() = DrawPoint(readFloat(), readFloat())

private fun java.io.DataInputStream.readPoints(): List<DrawPoint> {
    val size = readInt().also { require(it in 1..DrawLayer.MaxPoints) }
    return List(size) { readPoint() }
}

private fun java.io.DataInputStream.readTransform() = DrawTransform(
    readFloat(), readFloat(), readFloat(), readFloat(), readFloat(),
)
