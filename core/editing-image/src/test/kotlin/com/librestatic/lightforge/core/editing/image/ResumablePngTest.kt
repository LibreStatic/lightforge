package com.librestatic.lightforge.core.editing.image

import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import java.util.Random
import java.util.zip.Adler32
import java.util.zip.CRC32
import java.util.zip.Inflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResumablePngTest {
    @get:Rule val folder = TemporaryFolder()
    private val width = 300
    private val height = 230
    private val bandRows = 50

    /** Half noise, half flat, so that both long and short compressed blocks are covered. */
    private fun row(index: Int): ByteArray {
        val random = Random(index.toLong())
        return ByteArray(1 + width * 4) { at ->
            when {
                at == 0 -> 0
                index % 2 == 0 -> 40
                else -> random.nextInt(256).toByte()
            }
        }
    }

    private fun open(folderName: String) = PartialWork.open(File(folder.root, folderName), "s")

    /** Writes until [killAfterBands] bands are done in this run, then dies in the middle of the next one. */
    private fun run(name: String, killAfterBands: Int?, drawn: MutableList<Int>): File? {
        val png = ResumablePng(open(name), "image.png", width, height, extra)
        var bands = 0
        while (png.rows < height) {
            val top = png.rows
            val rows = minOf(bandRows, height - top)
            val band = png.band()
            repeat(rows) { offset ->
                if (bands == killAfterBands && offset == rows / 2) return null
                drawn += top + offset
                band.row(row(top + offset))
            }
            band.finish()
            band.close()
            bands++
        }
        return png.finish()
    }

    private val extra = byteArrayOf(0, 0, 0, 1) + "teST".toByteArray() + byteArrayOf(9) +
        CRC32().apply { update("teST".toByteArray()); update(9) }.value.let { crc -> ByteArray(4) { (crc shr (24 - it * 8)).toByte() } }

    @Test fun aPictureInterruptedAtEveryBandIsTheSameAsOneMadeInOneGo() {
        val whole = run("whole", null, mutableListOf())!!
        val drawn = mutableListOf<Int>()
        var result: File? = null
        var runs = 0
        while (result == null) { result = run("killed", 1, drawn); runs++ }
        assertTrue("runs=$runs", runs >= 5)
        assertArrayEquals(whole.readBytes(), result.readBytes())
        // A finished band is never drawn again: only the unfinished half of the band where it was killed is.
        val times = drawn.groupingBy { it }.eachCount()
        assertEquals(height, times.size)
        assertTrue(times.values.all { it <= 2 })
        assertEquals(1, times[0])
    }

    @Test fun theStreamIsAValidPng() {
        val bytes = run("whole", null, mutableListOf())!!.readBytes()
        assertArrayEquals(extra, pngChunks(bytes, setOf("teST")))
        val inflater = Inflater()
        val zlib = java.io.ByteArrayOutputStream()
        var at = 8
        while (at < bytes.size) {
            val length = java.nio.ByteBuffer.wrap(bytes, at, 4).int
            val crc = CRC32().apply { update(bytes, at + 4, 4 + length) }.value.toInt()
            assertEquals(crc, java.nio.ByteBuffer.wrap(bytes, at + 8 + length, 4).int)
            if (String(bytes, at + 4, 4) == "IDAT") zlib.write(bytes, at + 8, length)
            at += 12 + length
        }
        // The inflater itself checks the Adler-32 at the end of the stream.
        inflater.setInput(zlib.toByteArray())
        val pixels = ByteArray(height * (1 + width * 4) + 1)
        assertEquals(pixels.size - 1, inflater.inflate(pixels))
        assertTrue(inflater.finished())
        repeat(height) { index ->
            assertArrayEquals(row(index), pixels.copyOfRange(index * (1 + width * 4), (index + 1) * (1 + width * 4)))
        }
    }

    @Test fun checksumsCombine() {
        val random = Random(5)
        val first = ByteArray(70_001).also(random::nextBytes)
        val second = ByteArray(200_003).also(random::nextBytes)
        val whole = Adler32().apply { update(first); update(second) }.value
        assertEquals(whole, combineAdler(Adler32().apply { update(first) }.value, Adler32().apply { update(second) }.value, second.size.toLong()))
        assertEquals(1L, combineAdler(1L, 1L, 0L))
    }

    @Test fun anotherRecipeDoesNotReuseTheBands() {
        run("job", 2, mutableListOf())
        val other = PartialWork.open(File(folder.root, "job"), "other")
        assertNull(other.finished("image.png"))
        assertEquals(0, ResumablePng(other, "image.png", width, height).rows)
    }
}
