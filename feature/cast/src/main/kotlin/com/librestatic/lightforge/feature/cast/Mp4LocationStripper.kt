package com.librestatic.lightforge.feature.cast

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Removes location data from an MP4 copy in place. Every box that can carry a position is turned into a `free`
 * box of the same size with a zeroed payload, so no offset in the file changes and the sample tables stay valid:
 *
 * - `©xyz` (Android and QuickTime) and 3GPP `loci`, wherever they sit under `moov` (`udta`, `trak/udta`,
 *   `udta/meta/ilst`, `meta/ilst`);
 * - the `ilst` items that the QuickTime `keys` table names as location keys (`com.apple.quicktime.location.*`,
 *   and any other key containing "location" or "gps");
 * - XMP `uuid` boxes, which can carry exif:GPS* properties.
 *
 * Malformed structure throws [IOException]: a file that cannot be walked cannot be vouched for, and the caller
 * must not serve it. This only touches files the cast feature wrote itself, never the originals.
 */
object Mp4LocationStripper {
    private val XYZ = byteArrayOf(0xA9.toByte(), 'x'.code.toByte(), 'y'.code.toByte(), 'z'.code.toByte())
    private val FREE = "free".toByteArray(Charsets.ISO_8859_1)
    private val XMP_UUID = byteArrayOf(
        0xBE.toByte(), 0x7A, 0xCF.toByte(), 0xCB.toByte(), 0x97.toByte(), 0xA9.toByte(), 0x42, 0xE8.toByte(),
        0x9C.toByte(), 0x71, 0x99.toByte(), 0x94.toByte(), 0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte(),
    )
    private val CONTAINERS = setOf("moov", "trak", "mdia", "udta")
    private const val MAX_DEPTH = 8

    /** Returns how many location boxes were blanked. */
    fun strip(file: File): Int = RandomAccessFile(file, "rw").use { raf -> strip(raf) }

    internal fun strip(raf: RandomAccessFile): Int {
        var count = 0
        fun scan(from: Long, to: Long, depth: Int) {
            if (depth > MAX_DEPTH) throw IOException("MP4 boxes nested too deeply")
            for (box in boxes(raf, from, to)) {
                when {
                    box.isType(XYZ) || box.type == "loci" -> {
                        blank(raf, box)
                        count++
                    }
                    box.type == "uuid" && isXmp(raf, box) -> {
                        blank(raf, box)
                        count++
                    }
                    box.type == "meta" -> count += stripMeta(raf, box)
                    box.type in CONTAINERS -> scan(box.payloadStart, box.end, depth + 1)
                }
            }
        }
        scan(0, raf.length(), depth = 0)
        return count
    }

    /** `meta` is a full box in ISO files and a plain container in QuickTime; either way its `ilst` may hold a location. */
    private fun stripMeta(raf: RandomAccessFile, meta: Box): Int {
        var count = 0
        val children = metaChildren(raf, meta)
        val locationKeys = HashSet<Int>()
        for (child in children) {
            if (child.type == "keys") locationKeys += locationKeyIndexes(raf, child)
        }
        for (child in children) {
            when {
                child.type == "ilst" -> for (item in boxes(raf, child.payloadStart, child.end)) {
                    if (item.isType(XYZ) || item.type == "loci" || item.typeAsInt() in locationKeys) {
                        blank(raf, item)
                        count++
                    }
                }
                child.type == "meta" -> count += stripMeta(raf, child)
                child.isType(XYZ) || child.type == "loci" -> {
                    blank(raf, child)
                    count++
                }
                child.type == "uuid" && isXmp(raf, child) -> {
                    blank(raf, child)
                    count++
                }
            }
        }
        return count
    }

    private fun metaChildren(raf: RandomAccessFile, meta: Box): List<Box> {
        // A full box starts with 4 bytes of version/flags; a QuickTime one goes straight to its first child.
        if (meta.end - meta.payloadStart >= 4) {
            val full = runCatching { boxes(raf, meta.payloadStart + 4, meta.end) }.getOrNull()
            if (full != null && full.isNotEmpty() && full.first().type.all { it.code in 0x20..0x7E }) return full
        }
        return boxes(raf, meta.payloadStart, meta.end)
    }

    /** 1-based indexes of the `keys` entries whose name says they hold a location. */
    private fun locationKeyIndexes(raf: RandomAccessFile, keys: Box): Set<Int> {
        val length = keys.end - keys.payloadStart
        if (length < 8 || length > MAX_KEYS_BYTES) throw IOException("Malformed MP4 keys box")
        val data = ByteArray(length.toInt())
        raf.seek(keys.payloadStart)
        raf.readFully(data)
        val count = readInt(data, 4)
        val found = HashSet<Int>()
        var pos = 8
        for (index in 1..count) {
            if (pos + 8 > data.size) throw IOException("Malformed MP4 keys box")
            val size = readInt(data, pos)
            if (size < 8 || pos + size > data.size) throw IOException("Malformed MP4 keys box")
            val name = String(data, pos + 8, size - 8, Charsets.ISO_8859_1).lowercase()
            if ("location" in name || "gps" in name) found += index
            pos += size
        }
        return found
    }

    private fun isXmp(raf: RandomAccessFile, box: Box): Boolean {
        if (box.end - box.payloadStart < 16) return false
        val id = ByteArray(16)
        raf.seek(box.payloadStart)
        raf.readFully(id)
        return id.contentEquals(XMP_UUID)
    }

    private class Box(val type: String, val start: Long, val headerSize: Long, val end: Long) {
        val payloadStart: Long get() = start + headerSize
        private val typeBytes: ByteArray = type.toByteArray(Charsets.ISO_8859_1)
        fun isType(bytes: ByteArray) = typeBytes.contentEquals(bytes)
        fun typeAsInt(): Int = readInt(typeBytes, 0)
    }

    /** The boxes in [from, to), with their real header size (8 bytes, or 16 for a 64-bit size). */
    private fun boxes(raf: RandomAccessFile, from: Long, to: Long): List<Box> {
        val out = ArrayList<Box>()
        var pos = from
        val header = ByteArray(8)
        while (pos + 8 <= to) {
            raf.seek(pos)
            raf.readFully(header)
            var size = readInt(header, 0).toLong() and 0xFFFFFFFFL
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            var headerSize = 8L
            if (size == 1L) {
                val ext = ByteArray(8)
                raf.readFully(ext)
                size = ((readInt(ext, 0).toLong() and 0xFFFFFFFFL) shl 32) or (readInt(ext, 4).toLong() and 0xFFFFFFFFL)
                headerSize = 16
            } else if (size == 0L) {
                size = to - pos
            }
            if (size < headerSize || size < 0 || pos + size > to) throw IOException("Malformed MP4 box '$type'")
            out += Box(type, pos, headerSize, pos + size)
            pos += size
        }
        return out
    }

    private fun blank(raf: RandomAccessFile, box: Box) {
        // The type always sits 4 bytes into the box, whatever the header size; the payload follows the real header.
        raf.seek(box.start + 4)
        raf.write(FREE)
        raf.seek(box.payloadStart)
        val zeros = ByteArray(4096)
        var left = box.end - box.payloadStart
        while (left > 0) {
            val n = minOf(left, zeros.size.toLong()).toInt()
            raf.write(zeros, 0, n)
            left -= n
        }
    }

    private const val MAX_KEYS_BYTES = 1L shl 20

    private fun readInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF shl 24) or (b[off + 1].toInt() and 0xFF shl 16) or
            (b[off + 2].toInt() and 0xFF shl 8) or (b[off + 3].toInt() and 0xFF)
}
