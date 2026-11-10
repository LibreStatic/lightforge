package com.librestatic.lightforge.core.mediastore

import java.io.IOException
import java.io.InputStream

/**
 * Which part of the full sphere an equirectangular photo covers, as fractions of the full 360 x 180 degree
 * canvas. A complete sphere is `left = 0, top = 0, width = 1, height = 1`; a partial panorama covers less.
 */
data class SphereCoverage(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    /** True when the photo covers the whole sphere. */
    val isFull: Boolean get() = left == 0f && top == 0f && width >= 1f && height >= 1f

    companion object {
        val Full = SphereCoverage(0f, 0f, 1f, 1f)
    }
}

/** The Google Photo Sphere (GPano) XMP properties of an image. Absent properties are null. */
data class PhotoSphereInfo(
    val croppedWidth: Int?,
    val croppedHeight: Int?,
    val fullWidth: Int?,
    val fullHeight: Int?,
    val leftPixels: Int?,
    val topPixels: Int?,
    /** Compass heading of the image centre, in degrees; null when not declared. */
    val headingDegrees: Float?,
) {
    /**
     * The covered part of the sphere. Without a complete set of size properties the photo is assumed to be a
     * full sphere (the usual case for cameras that only write the projection type).
     */
    val coverage: SphereCoverage
        get() {
            val fullW = fullWidth?.takeIf { it > 0 }
            val fullH = fullHeight?.takeIf { it > 0 }
            val cropW = croppedWidth?.takeIf { it > 0 }
            val cropH = croppedHeight?.takeIf { it > 0 }
            if (fullW == null || fullH == null || cropW == null || cropH == null) return SphereCoverage.Full
            val left = (leftPixels ?: 0).coerceAtLeast(0)
            val top = (topPixels ?: 0).coerceAtLeast(0)
            return SphereCoverage(
                left = (left.toFloat() / fullW).coerceIn(0f, 1f),
                top = (top.toFloat() / fullH).coerceIn(0f, 1f),
                width = (cropW.toFloat() / fullW).coerceIn(0f, 1f),
                height = (cropH.toFloat() / fullH).coerceIn(0f, 1f),
            )
        }
}

/**
 * Detects photo spheres and panoramas that declare themselves through the GPano XMP namespace. It only
 * looks at the first [HeaderBytes] of the file and never decodes pixels; an image is a sphere only when it
 * says `GPano:ProjectionType = equirectangular` (a 2:1 aspect ratio alone proves nothing) and does not turn
 * `GPano:UsePanoramaViewer` off.
 *
 * JPEG files are walked segment by segment (XMP lives in APP1); for any other container (HEIC, AVIF, ...)
 * the XMP packet is located by its markers, which is enough for the packets cameras write near the start.
 */
object PhotoSphereProbe {
    /** Enough for the APP1 XMP of every camera app, without reading the image. */
    const val HeaderBytes: Int = 128 * 1024

    private val xmpSignature = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)

    /** Reads at most [HeaderBytes] from [input] and probes them. An unreadable stream is not a sphere. */
    fun probe(input: InputStream): PhotoSphereInfo? {
        val head = ByteArray(HeaderBytes)
        var read = 0
        try {
            while (read < head.size) {
                val n = input.read(head, read, head.size - read)
                if (n <= 0) break
                read += n
            }
        } catch (_: IOException) {
            return null
        }
        return probe(head, read)
    }

    /** Probes the first [length] bytes of [head]. */
    fun probe(head: ByteArray, length: Int = head.size): PhotoSphereInfo? {
        val size = length.coerceIn(0, head.size)
        val packet = jpegPacket(head, size) ?: rawPacket(head, size) ?: return null
        return parse(packet)
    }

    private fun jpegPacket(bytes: ByteArray, size: Int): String? {
        if (size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return null
        var pos = 2
        while (pos + 4 <= size) {
            if (bytes[pos] != 0xFF.toByte()) return null
            while (pos < size && bytes[pos] == 0xFF.toByte()) pos++
            if (pos >= size) return null
            val marker = bytes[pos].toInt() and 0xFF
            pos++
            if (marker == 0xDA || marker == 0xD9) return null
            if (marker == 0x01 || marker in 0xD0..0xD7) continue
            if (pos + 2 > size) return null
            val length = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (length < 2) return null
            val dataStart = pos + 2
            // A segment cut by the end of the header is read as far as it goes.
            val dataEnd = minOf(pos + length, size)
            if (marker == 0xE1 && dataEnd - dataStart >= xmpSignature.size && startsWith(bytes, dataStart, xmpSignature)) {
                return String(bytes, dataStart + xmpSignature.size, dataEnd - dataStart - xmpSignature.size, Charsets.UTF_8)
            }
            pos += length
        }
        return null
    }

    private fun rawPacket(bytes: ByteArray, size: Int): String? {
        val start = indexOf(bytes, size, "<x:xmpmeta")
        if (start < 0) return null
        val endMarker = indexOf(bytes, size, "</x:xmpmeta>", from = start)
        val end = if (endMarker >= 0) endMarker + "</x:xmpmeta>".length else size
        return String(bytes, start, end - start, Charsets.UTF_8)
    }

    /** Parses a GPano description out of an XMP [packet]; null when it is not an equirectangular panorama. */
    internal fun parse(packet: String): PhotoSphereInfo? {
        if (!packet.contains("GPano:")) return null
        if (property(packet, "ProjectionType")?.trim()?.equals("equirectangular", ignoreCase = true) != true) return null
        if (property(packet, "UsePanoramaViewer")?.trim()?.equals("false", ignoreCase = true) == true) return null
        return PhotoSphereInfo(
            croppedWidth = intProperty(packet, "CroppedAreaImageWidthPixels"),
            croppedHeight = intProperty(packet, "CroppedAreaImageHeightPixels"),
            fullWidth = intProperty(packet, "FullPanoWidthPixels"),
            fullHeight = intProperty(packet, "FullPanoHeightPixels"),
            leftPixels = intProperty(packet, "CroppedAreaLeftPixels"),
            topPixels = intProperty(packet, "CroppedAreaTopPixels"),
            headingDegrees = property(packet, "PoseHeadingDegrees")?.trim()?.toFloatOrNull(),
        )
    }

    /** A GPano property written either as an attribute or as a child element. */
    private fun property(packet: String, name: String): String? {
        val key = Regex.escape("GPano:$name")
        Regex("""$key\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(packet)?.let { m ->
            return m.groups[1]?.value ?: m.groups[2]?.value
        }
        return Regex("""<$key\s*>([^<]*)</$key\s*>""").find(packet)?.groups?.get(1)?.value
    }

    private fun intProperty(packet: String, name: String): Int? {
        val text = property(packet, name)?.trim() ?: return null
        return text.toIntOrNull() ?: text.toDoubleOrNull()?.toInt()
    }

    private fun startsWith(bytes: ByteArray, at: Int, prefix: ByteArray): Boolean {
        for (i in prefix.indices) if (bytes[at + i] != prefix[i]) return false
        return true
    }

    private fun indexOf(bytes: ByteArray, size: Int, needle: String, from: Int = 0): Int {
        val pattern = needle.toByteArray(Charsets.US_ASCII)
        outer@ for (start in from..size - pattern.size) {
            for (i in pattern.indices) if (bytes[start + i] != pattern[i]) continue@outer
            return start
        }
        return -1
    }
}
