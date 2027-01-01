package com.librestatic.lightforge.core.editing.image

import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.Adler32
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * An RGBA PNG written in bands of rows, each of which stays done if the app is closed.
 *
 * A PNG holds one zlib stream, and a compressor's state cannot be saved. Here every band is compressed on its own and
 * ends on a byte boundary, so the bands simply follow each other and any decoder reads them as one stream. Only the
 * running checksum of the stream has to be carried over, which goes in the note of each step.
 */
internal class ResumablePng(
    work: PartialWork,
    private val name: String,
    private val width: Int,
    height: Int,
    /** Whole chunks that belong between the header and the picture, such as the capture metadata. */
    extraChunks: ByteArray = ByteArray(0),
) : AutoCloseable {
    private val file = work.growing(name)
    private var adler = 1L

    /** Rows already done, from this run and earlier ones. */
    var rows = 0
        private set

    init {
        val saved = file.note?.split(' ')
        if (saved != null) {
            rows = saved[0].toInt()
            adler = saved[1].toLong()
        } else {
            val head = ByteArrayOutputStream()
            head.write(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
            val header = ByteArray(13)
            writeInt(header, 0, width)
            writeInt(header, 4, height)
            header[8] = 8
            header[9] = 6
            writeChunk(head, "IHDR", header)
            head.write(extraChunks)
            // The two bytes that open a zlib stream; the bands that follow are raw deflate blocks.
            writeChunk(head, "IDAT", byteArrayOf(0x78, 0x9c.toByte()))
            file.output.write(head.toByteArray())
            commit()
        }
    }

    /** Starts the next band. Nothing of it counts until [Band.finish]. */
    fun band(): Band = Band()

    inner class Band internal constructor() : AutoCloseable {
        private val deflater = Deflater(6, true)
        private val checksum = Adler32()
        private val compressed = ByteArray(BlockBytes)
        private var used = 0
        private var bytes = 0L
        private var added = 0

        /** One row: the filter byte 0 followed by RGBA pixels. */
        fun row(data: ByteArray) {
            require(data.size == 1 + width * 4)
            checksum.update(data)
            bytes += data.size
            added++
            deflater.setInput(data)
            while (!deflater.needsInput()) drain(Deflater.NO_FLUSH)
        }

        fun finish() {
            // Ends the band on a byte boundary without ending the stream. A full block may still hide more output.
            while (drain(Deflater.SYNC_FLUSH)) Unit
            flush()
            adler = combineAdler(adler, checksum.value, bytes)
            rows += added
            commit()
        }

        /** True when the output buffer was filled, so there can be more. */
        private fun drain(mode: Int): Boolean {
            val room = compressed.size - used
            val count = deflater.deflate(compressed, used, room, mode)
            used += count
            val full = count == room
            if (used == compressed.size) flush()
            return full
        }

        private fun flush() {
            if (used == 0) return
            writeChunk(file.output, "IDAT", compressed, used)
            used = 0
        }

        override fun close() = deflater.end()
    }

    /** Ends the picture and keeps it as the finished part. */
    fun finish(): File {
        val tail = ByteArrayOutputStream()
        // An empty last deflate block and the checksum that close the zlib stream.
        val end = ByteArray(6)
        end[0] = 3
        writeInt(end, 2, adler.toInt())
        writeChunk(tail, "IDAT", end)
        writeChunk(tail, "IEND", ByteArray(0))
        file.output.write(tail.toByteArray())
        return file.finish()
    }

    override fun close() = file.close()

    private fun commit() = file.commit("$rows $adler")

    private companion object {
        const val BlockBytes = 256 * 1_024
    }
}

/** The checksum of two stretches of data in a row, from the one of each: zlib's adler32_combine. */
internal fun combineAdler(first: Long, second: Long, secondLength: Long): Long {
    val base = 65_521L
    val remainder = secondLength % base
    val low1 = first and 0xffff
    val high1 = (first ushr 16) and 0xffff
    val low2 = second and 0xffff
    val high2 = (second ushr 16) and 0xffff
    val low = (low1 + low2 + base - 1) % base
    val high = (high1 + high2 + remainder * low1 + base - remainder) % base
    return (high shl 16) or low
}

/** The chunks of [png] named in [names], whole, or empty when there are none. */
internal fun pngChunks(png: ByteArray, names: Set<String>): ByteArray {
    val found = ByteArrayOutputStream()
    var at = 8
    while (at + 12 <= png.size) {
        val length = (0 until 4).fold(0) { value, index -> (value shl 8) or (png[at + index].toInt() and 0xff) }
        if (length < 0 || at + 12 + length > png.size) break
        if (String(png, at + 4, 4, Charsets.US_ASCII) in names) found.write(png, at, 12 + length)
        at += 12 + length
    }
    return found.toByteArray()
}

private fun writeChunk(output: OutputStream, type: String, data: ByteArray, size: Int = data.size) {
    val head = ByteArray(8)
    writeInt(head, 0, size)
    type.toByteArray(Charsets.US_ASCII).copyInto(head, 4)
    val crc = CRC32()
    crc.update(head, 4, 4)
    crc.update(data, 0, size)
    val tail = ByteArray(4)
    writeInt(tail, 0, crc.value.toInt())
    output.write(head)
    output.write(data, 0, size)
    output.write(tail)
}

private fun writeInt(buffer: ByteArray, offset: Int, value: Int) {
    buffer[offset] = (value ushr 24).toByte()
    buffer[offset + 1] = (value ushr 16).toByte()
    buffer[offset + 2] = (value ushr 8).toByte()
    buffer[offset + 3] = value.toByte()
}
