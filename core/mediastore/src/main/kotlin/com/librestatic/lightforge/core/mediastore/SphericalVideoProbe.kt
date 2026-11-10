package com.librestatic.lightforge.core.mediastore

/** Random access to the bytes of a file, so only a few boxes are ever read. */
interface ByteSource {
    val size: Long

    /** Up to [length] bytes at [offset]; shorter (or empty) at the end of the file. */
    fun read(offset: Long, length: Int): ByteArray
}

/** [ByteSource] over an in-memory array (tests, small headers). */
fun ByteArray.asByteSource(): ByteSource = object : ByteSource {
    override val size: Long get() = this@asByteSource.size.toLong()
    override fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset >= size) return ByteArray(0)
        val end = minOf(size, offset + length).toInt()
        return this@asByteSource.copyOfRange(offset.toInt(), end)
    }
}

/** How the two eyes of a stereoscopic spherical video are packed in the frame. */
enum class StereoLayout { Mono, TopBottom, LeftRight }

/** An equirectangular 360 video: its [stereo] packing and the [coverage] of the sphere the frame holds. */
data class SphericalVideoInfo(
    val stereo: StereoLayout,
    val coverage: SphereCoverage,
)

/**
 * Detects 360 degree equirectangular MP4/MOV videos from their metadata without decoding anything. It hops
 * over the top-level boxes (so a `moov` at the end of the file costs one read), reads the `moov` and any
 * `uuid` box (the XMP packet) of at most [MaximumBoxBytes], and looks for
 *  - the Spherical Video V2 `sv3d` box (found by walking the sample entry boxes, never by byte search) with an `equi` projection (and its `st3d` stereo mode), or
 *  - the V1 XMP `GSpherical:Spherical = true` (equirectangular unless it says otherwise).
 *
 * Cubemap and mesh projections are not supported and report null, so no chip is offered for them.
 * Stereo videos are reported with their layout; the viewer shows the first (left / top) eye.
 */
object SphericalVideoProbe {
    const val MaximumBoxBytes = 4 * 1024 * 1024
    private const val MaximumTopLevelBoxes = 64

    fun probe(source: ByteSource): SphericalVideoInfo? {
        var offset = 0L
        var boxes = 0
        while (offset + 8 <= source.size && boxes++ < MaximumTopLevelBoxes) {
            val header = source.read(offset, 16)
            if (header.size < 8) return null
            var size = u32(header, 0)
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            var headerSize = 8
            if (size == 1L) {
                if (header.size < 16) return null
                size = (u32(header, 8) shl 32) or u32(header, 12)
                headerSize = 16
            } else if (size == 0L) {
                size = source.size - offset
            }
            if (size < headerSize) return null
            if ((type == "moov" || type == "uuid") && size - headerSize <= MaximumBoxBytes) {
                val body = source.read(offset + headerSize, (size - headerSize).toInt())
                (if (type == "moov") parseMoov(body) else parseXmp(body))?.let { return it }
            }
            offset += size
        }
        return null
    }

    /** The sample-entry fixed header of a visual sample entry (ISO 14496-12 VisualSampleEntry), after the box header. */
    private const val VisualSampleEntryHeader = 78
    private const val MaximumDepthEntries = 16

    /** Walks `moov > trak > mdia > minf > stbl > stsd > sample entry > sv3d / st3d`, plus the XMP in `uuid` boxes. */
    internal fun parseMoov(body: ByteArray): SphericalVideoInfo? {
        for (trak in children(body, 0, body.size, "trak")) {
            val mdia = child(body, trak, "mdia") ?: continue
            val minf = child(body, mdia, "minf") ?: continue
            val stbl = child(body, minf, "stbl") ?: continue
            val stsd = child(body, stbl, "stsd") ?: continue
            // stsd: full box header (4) and the entry count (4), then the sample entries.
            if (stsd.last - stsd.first < 8) continue
            for (entry in boxes(body, stsd.first + 8, stsd.last, MaximumDepthEntries)) {
                val childrenStart = entry.first + VisualSampleEntryHeader
                if (childrenStart > entry.last) continue
                var sv3d: IntRange? = null
                var st3d: IntRange? = null
                for ((type, range) in boxesWithType(body, childrenStart, entry.last)) {
                    if (type == "sv3d") sv3d = range else if (type == "st3d") st3d = range
                }
                if (sv3d != null) parseSv3d(body, sv3d, st3d)?.let { return it }
            }
            for (uuid in children(body, trak.first, trak.last, "uuid")) parseXmp(body.copyOfRange(uuid.first, uuid.last))?.let { return it }
        }
        for (uuid in children(body, 0, body.size, "uuid")) parseXmp(body.copyOfRange(uuid.first, uuid.last))?.let { return it }
        return null
    }

    private fun parseSv3d(body: ByteArray, sv3d: IntRange, st3d: IntRange?): SphericalVideoInfo? {
        val proj = child(body, sv3d, "proj") ?: return null
        // Only an equirectangular projection is rendered; cubemap (cbmp) and mesh (mshp) are not.
        val equi = child(body, proj, "equi") ?: return null
        // equi: full box (4 bytes) then four 0.32 fixed-point crop bounds: top, bottom, left, right.
        val bounds = equi.first + 4
        var coverage = SphereCoverage.Full
        if (bounds + 16 <= equi.last) {
            val top = u32(body, bounds) / FixedOne
            val bottom = u32(body, bounds + 4) / FixedOne
            val left = u32(body, bounds + 8) / FixedOne
            val right = u32(body, bounds + 12) / FixedOne
            val width = 1.0 - left - right
            val height = 1.0 - top - bottom
            if ((left > 0 || right > 0 || top > 0 || bottom > 0) && width > 0.01 && height > 0.01) {
                coverage = SphereCoverage(left.toFloat(), top.toFloat(), width.toFloat(), height.toFloat())
            }
        }
        // st3d: full box (4 bytes) then stereo_mode: 0 mono, 1 top-bottom, 2 left-right.
        val stereo = if (st3d != null && st3d.first + 5 <= st3d.last) {
            when (body[st3d.first + 4].toInt()) {
                1 -> StereoLayout.TopBottom
                2 -> StereoLayout.LeftRight
                else -> StereoLayout.Mono
            }
        } else {
            StereoLayout.Mono
        }
        return SphericalVideoInfo(stereo, coverage)
    }

    /** Payload range (start until end, exclusive as `first..last`) of each box in `[from, to)`. Stops at the first malformed box. */
    private fun boxesWithType(body: ByteArray, from: Int, to: Int): List<Pair<String, IntRange>> {
        val result = ArrayList<Pair<String, IntRange>>()
        var at = from
        while (at + 8 <= to && result.size < 256) {
            val size = u32(body, at)
            if (size < 8 || at + size > to) break
            result += String(body, at + 4, 4, Charsets.ISO_8859_1) to (at + 8..at + size.toInt())
            at += size.toInt()
        }
        return result
    }

    private fun boxes(body: ByteArray, from: Int, to: Int, limit: Int): List<IntRange> =
        boxesWithType(body, from, to).take(limit).map { it.second }

    private fun children(body: ByteArray, from: Int, to: Int, type: String): List<IntRange> =
        boxesWithType(body, from, to).filter { it.first == type }.map { it.second }

    private fun children(body: ByteArray, parent: IntRange, type: String) = children(body, parent.first, parent.last, type)

    private fun child(body: ByteArray, parent: IntRange, type: String): IntRange? = children(body, parent, type).firstOrNull()

    private fun parseXmp(body: ByteArray): SphericalVideoInfo? {
        if (indexOf(body, "GSpherical:") < 0) return null
        val text = String(body, Charsets.UTF_8)
        val spherical = value(text, "Spherical")?.trim()?.equals("true", ignoreCase = true) == true
        if (!spherical) return null
        val projection = value(text, "ProjectionType")?.trim()
        if (projection != null && !projection.equals("equirectangular", ignoreCase = true)) return null
        val stereo = when (value(text, "StereoMode")?.trim()?.lowercase()) {
            "top-bottom" -> StereoLayout.TopBottom
            "left-right" -> StereoLayout.LeftRight
            else -> StereoLayout.Mono
        }
        return SphericalVideoInfo(stereo, SphereCoverage.Full)
    }

    private fun value(text: String, name: String): String? {
        val key = Regex.escape("GSpherical:$name")
        Regex("""$key\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(text)?.let { return it.groups[1]?.value ?: it.groups[2]?.value }
        return Regex("""<$key\s*>([^<]*)</$key\s*>""").find(text)?.groups?.get(1)?.value
    }

    private const val FixedOne = 4294967296.0

    private fun u32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    private fun indexOf(bytes: ByteArray, needle: String): Int {
        val pattern = needle.toByteArray(Charsets.ISO_8859_1)
        outer@ for (start in 0..bytes.size - pattern.size) {
            for (i in pattern.indices) if (bytes[start + i] != pattern[i]) continue@outer
            return start
        }
        return -1
    }
}
