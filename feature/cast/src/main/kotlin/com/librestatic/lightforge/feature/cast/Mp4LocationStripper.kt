package com.librestatic.lightforge.feature.cast

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Removes the GPS location atom from an MP4 copy in place. The atom (`moov/udta/©xyz`, also 3GPP `loci`) is
 * turned into a `free` box of the same size with a zeroed payload, so no offset in the file changes and
 * the sample tables stay valid. This only touches files the cast feature wrote itself, never the originals.
 */
object Mp4LocationStripper {
    private val XYZ = byteArrayOf(0xA9.toByte(), 'x'.code.toByte(), 'y'.code.toByte(), 'z'.code.toByte())
    private val LOCI = "loci".toByteArray(Charsets.ISO_8859_1)
    private val FREE = "free".toByteArray(Charsets.ISO_8859_1)

    /** Returns how many location boxes were blanked. */
    fun strip(file: File): Int = RandomAccessFile(file, "rw").use { raf -> strip(raf) }

    internal fun strip(raf: RandomAccessFile): Int {
        var count = 0
        walk(raf, 0, raf.length()) { type, start, end ->
            if (type == "moov") walk(raf, start, end) { t2, s2, e2 ->
                if (t2 == "udta") walk(raf, s2, e2) { t3, s3, e3 ->
                    if (t3.toByteArray(Charsets.ISO_8859_1).contentEquals(XYZ) || t3 == "loci") {
                        blank(raf, s3, e3)
                        count++
                    }
                }
            }
        }
        return count
    }

    /** Calls [visit] with (type, payloadStart, payloadEnd) for each box in [from, to). */
    private fun walk(raf: RandomAccessFile, from: Long, to: Long, visit: (String, Long, Long) -> Unit) {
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
            if (size < headerSize || pos + size > to) throw IOException("Malformed MP4 box '$type'")
            visit(type, pos + headerSize, pos + size)
            pos += size
        }
    }

    private fun blank(raf: RandomAccessFile, payloadStart: Long, payloadEnd: Long) {
        // The type field sits 4 bytes before the payload of a regular (8-byte header) box.
        raf.seek(payloadStart - 4)
        raf.write(FREE)
        val zeros = ByteArray(4096)
        var left = payloadEnd - payloadStart
        while (left > 0) {
            val n = minOf(left, zeros.size.toLong()).toInt()
            raf.write(zeros, 0, n)
            left -= n
        }
    }

    private fun readInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF shl 24) or (b[off + 1].toInt() and 0xFF shl 16) or
            (b[off + 2].toInt() and 0xFF shl 8) or (b[off + 3].toInt() and 0xFF)
}
