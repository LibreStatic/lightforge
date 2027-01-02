package com.librestatic.lightforge.core.thumbnail

import java.io.InputStream

/**
 * Whether the file structure mentions a gain map, so that plain SDR files skip the extra decode;
 * the decoded bitmap stays the authority. Follows the container instead of reading a fixed prefix:
 * JPEG APP1/APP2 segments up to the first scan, and the `meta` box of HEIF/AVIF wherever it sits.
 * ISO 21496-1 files need not carry the Ultra HDR XMP, so its segment name and `tmap` item count too.
 */
internal fun advertisesGainmap(input: InputStream): Boolean {
    val start = ByteArray(2)
    if (!input.readFully(start)) return false
    return if (start[0] == 0xFF.toByte() && start[1] == 0xD8.toByte()) {
        jpegAdvertisesGainmap(input)
    } else {
        isoBmffAdvertisesGainmap(input, start)
    }
}

private fun jpegAdvertisesGainmap(input: InputStream): Boolean {
    while (true) {
        if (input.read() != 0xFF) return false
        var marker = input.read()
        while (marker == 0xFF) marker = input.read()
        // End of stream, start of scan or end of image: no more metadata segments.
        if (marker < 0 || marker == 0xDA || marker == 0xD9) return false
        if (marker == 0x01 || marker in 0xD0..0xD7) continue
        val high = input.read()
        val low = input.read()
        val length = (high shl 8 or low) - 2
        if (high < 0 || low < 0 || length < 0) return false
        if (marker == 0xE1 || marker == 0xE2) {
            val payload = ByteArray(length)
            if (!input.readFully(payload)) return false
            if (JpegNeedles.any { containsAscii(payload, length, it) }) return true
        } else if (!input.skipFully(length.toLong())) {
            return false
        }
    }
}

private fun isoBmffAdvertisesGainmap(input: InputStream, start: ByteArray): Boolean {
    var header = ByteArray(8)
    start.copyInto(header)
    if (!input.readFully(header, from = start.size)) return false
    var first = true
    while (true) {
        val type = String(header, 4, 4, Charsets.US_ASCII)
        if (first && type != "ftyp") return false
        first = false
        var size = bigEndian(header, 0, 4)
        var headerSize = 8L
        if (size == 1L) {
            val large = ByteArray(8)
            if (!input.readFully(large)) return false
            size = bigEndian(large, 0, 8)
            headerSize = 16L
        }
        // Size 0 means the box runs to the end of the file.
        val body = if (size == 0L) Long.MAX_VALUE else size - headerSize
        if (body < 0) return false
        if (type == "meta") return input.containsAny(body, IsoNeedles)
        if (size == 0L || !input.skipFully(body)) return false
        header = ByteArray(8)
        if (!input.readFully(header)) return false
    }
}

/** Searches the next [length] bytes in bounded chunks, keeping enough overlap to join split names. */
private fun InputStream.containsAny(length: Long, needles: List<String>): Boolean {
    val overlap = needles.maxOf { it.length } - 1
    val buffer = ByteArray(ScanChunkBytes + overlap)
    var remaining = length
    var kept = 0
    while (remaining > 0) {
        val read = read(buffer, kept, minOf(remaining, ScanChunkBytes.toLong()).toInt())
        if (read < 0) return false
        remaining -= read
        val filled = kept + read
        if (needles.any { containsAscii(buffer, filled, it) }) return true
        kept = minOf(filled, overlap)
        buffer.copyInto(buffer, 0, filled - kept, filled)
    }
    return false
}

private fun InputStream.readFully(target: ByteArray, from: Int = 0): Boolean {
    var position = from
    while (position < target.size) {
        val read = read(target, position, target.size - position)
        if (read < 0) return false
        position += read
    }
    return true
}

private fun InputStream.skipFully(count: Long): Boolean {
    var remaining = count
    while (remaining > 0) {
        val skipped = skip(remaining)
        if (skipped > 0) {
            remaining -= skipped
        } else {
            if (read() < 0) return false
            remaining--
        }
    }
    return true
}

private fun bigEndian(data: ByteArray, from: Int, count: Int): Long {
    var value = 0L
    for (i in from until from + count) value = value shl 8 or (data[i].toLong() and 0xFF)
    return value
}

internal fun containsAscii(data: ByteArray, length: Int, needle: String): Boolean {
    val pattern = needle.toByteArray(Charsets.US_ASCII)
    if (pattern.isEmpty() || length < pattern.size) return false
    outer@ for (start in 0..length - pattern.size) {
        for (i in pattern.indices) if (data[start + i] != pattern[i]) continue@outer
        return true
    }
    return false
}

private const val ScanChunkBytes = 64 * 1024
private val JpegNeedles = listOf("hdrgm", "gainmap", "GainMap", "urn:iso:std:iso:ts:21496")
private val IsoNeedles = listOf("tmap", "hdrgm", "gainmap", "GainMap")
