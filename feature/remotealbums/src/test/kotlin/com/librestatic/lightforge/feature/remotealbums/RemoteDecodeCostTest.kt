package com.librestatic.lightforge.feature.remotealbums

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteDecodeCostTest {
    @get:Rule val folder = TemporaryFolder()

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun png(depth: Int, colour: Int, interlaced: Int) =
        bytes(0x89) + "PNG\r\n".toByteArray() + bytes(0x1a, 0x0a, 0, 0, 0, 13) + "IHDR".toByteArray() +
            bytes(0, 0, 0x1f, 0x40, 0, 0, 0x17, 0x70, depth, colour, 0, 0, interlaced) + ByteArray(4)

    /** With data about the photo before its frame, longer than what is looked at first. */
    private fun jpeg(frame: Int) =
        bytes(0xff, 0xd8, 0xff, 0xe1, 0x40, 0x00) + ByteArray(0x4000 - 2) + bytes(0xff, frame, 0, 17) + ByteArray(15)

    private fun webp(kind: String) = "RIFF".toByteArray() + ByteArray(4) + "WEBP$kind".toByteArray() + ByteArray(20)

    private fun perPixel(photo: ByteArray) = RemoteDecodeCost.perPixel(DataInputStream(ByteArrayInputStream(photo).buffered()))

    @Test
    fun onlyWhatIsPutTogetherWholeTakesMemory() {
        assertEquals(0, perPixel(png(8, 2, interlaced = 0)))
        assertEquals(3, perPixel(png(8, 2, interlaced = 1)))
        assertEquals(8, perPixel(png(16, 6, interlaced = 1)))
        assertEquals(1, perPixel(png(1, 3, interlaced = 1)))
        assertEquals(0, perPixel(jpeg(0xc0)))
        assertEquals(6, perPixel(jpeg(0xc2)))
        assertEquals(0, perPixel(webp("VP8 ")))
        assertEquals(4, perPixel(webp("VP8L")))
        assertEquals("not known", 4, perPixel("\u0000\u0000\u0000\u0020ftypheic".toByteArray() + ByteArray(30)))
        assertEquals("nothing in it", 4, perPixel(ByteArray(3)))
    }

    @Test
    fun aLargeOneCountsByItsSize() {
        fun file(content: ByteArray): File = folder.newFile().apply { writeBytes(content) }
        assertEquals(RemoteDecodeCost.Least, RemoteDecodeCost.of(file(png(8, 2, 0)), 8_000, 6_000))
        assertEquals(RemoteDecodeCost.Least + 144_000_000, RemoteDecodeCost.of(file(png(8, 2, 1)), 8_000, 6_000))
        assertTrue("cut in the middle", RemoteDecodeCost.of(file(jpeg(0xc2).copyOf(100)), 8_000, 6_000) > 100_000_000)
    }
}
