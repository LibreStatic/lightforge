package com.librestatic.lightforge.feature.remotealbums

import java.io.DataInputStream
import java.io.File
import java.io.IOException

/**
 * About how much memory it takes to make a thumbnail of a photo. Most photos are read a few lines at a time and take
 * next to nothing, however large. Some can only be put together whole. Measured with 8000 x 6000: 1 MB for a PNG and 2
 * for a JPEG, but 139 for an interlaced PNG, 275 with 16 bits, 182 for a WebP without loss and 277 for a progressive JPEG.
 */
internal object RemoteDecodeCost {
    /** What any of them takes. */
    const val Least = 4L * 1024 * 1024

    fun of(file: File, width: Int, height: Int): Long {
        // Its size could not be read this way, so it is a format with a decoder of its own.
        val pixels = if (width > 0 && height > 0) width.toLong() * height else UnknownPixels
        val each =
            try {
                file.inputStream().buffered().use { perPixel(DataInputStream(it)) }
            } catch (_: IOException) {
                Whole
            }
        return Least + pixels * each
    }

    /** Bytes for each point of the photo, 0 when it is read by lines. */
    internal fun perPixel(input: DataInputStream): Int {
        val start = ByteArray(32)
        input.mark(start.size)
        var read = 0
        while (read < start.size) read += input.read(start, read, start.size - read).also { if (it < 0) return Whole }
        fun at(index: Int) = start[index].toInt() and 0xff
        fun text(from: Int, to: Int) = String(start, from, to - from, Charsets.ISO_8859_1)
        return when {
            text(1, 4) == "PNG" ->
                if (at(28) == 0) 0
                else (at(24) * when (at(25)) { 2 -> 3; 4 -> 2; 6 -> 4; else -> 1 } + 7) / 8
            at(0) == 0xff && at(1) == 0xd8 -> {
                input.reset()
                if (isProgressive(input)) 6 else 0
            }
            text(0, 4) == "RIFF" && text(8, 12) == "WEBP" -> if (text(12, 16) == "VP8 ") 0 else Whole
            text(0, 3) == "GIF" -> 1
            text(0, 2) == "BM" -> 0
            else -> Whole
        }
    }

    /** What the frame of a JPEG says of itself comes after the data about the photo. */
    private fun isProgressive(input: DataInputStream): Boolean {
        input.readUnsignedShort()
        while (true) {
            while (input.readUnsignedByte() != 0xff) Unit
            var mark = 0xff
            while (mark == 0xff) mark = input.readUnsignedByte()
            when (mark) {
                0xc2, 0xc6, 0xca, 0xce -> return true
                0xc0, 0xc1, 0xc3, 0xda, 0xd9 -> return false
            }
            var left = input.readUnsignedShort() - 2
            while (left > 0) {
                val skipped = input.skipBytes(left)
                if (skipped <= 0) throw IOException("It ended early")
                left -= skipped
            }
        }
    }

    private const val Whole = 4
    private const val UnknownPixels = 12_000_000L
}
