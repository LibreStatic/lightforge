package com.librestatic.lightforge.feature.cast

import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Mp4LocationStripperTest {
    private val files = mutableListOf<File>()

    @After fun cleanUp() = files.forEach { it.delete() }

    private fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun box(type: String, payload: ByteArray = ByteArray(0)): ByteArray =
        int(8 + payload.size) + type.toByteArray(Charsets.ISO_8859_1) + payload

    /** A box with a 64-bit size field: 16-byte header. */
    private fun bigBox(type: String, payload: ByteArray): ByteArray {
        val size = 16L + payload.size
        return int(1) + type.toByteArray(Charsets.ISO_8859_1) + int((size ushr 32).toInt()) + int(size.toInt()) + payload
    }

    private fun fullBox(type: String, payload: ByteArray) = box(type, ByteArray(4) + payload)

    private fun write(vararg parts: ByteArray): File {
        val f = File.createTempFile("cast", ".mp4")
        files += f
        f.writeBytes(parts.reduce { a, b -> a + b })
        return f
    }

    private val xyzText = "+48.8584+002.2945/"
    private fun xyz() = box("©xyz", xyzText.toByteArray())
    private val ftyp get() = box("ftyp", "isom".toByteArray())
    private val mdat get() = box("mdat", ByteArray(64) { 7 })

    private fun assertStripped(file: File, original: ByteArray, expected: Int, vararg gone: String) {
        assertEquals(expected, Mp4LocationStripper.strip(file))
        val out = file.readBytes()
        assertEquals(original.size, out.size)
        val text = String(out, Charsets.ISO_8859_1)
        for (g in gone) assertFalse("'$g' survived", text.contains(g))
        assertTrue(out.takeLast(64).all { it == 7.toByte() })
        assertEquals(0, Mp4LocationStripper.strip(file))
    }

    @Test fun movUdtaLocationIsBlankedWithoutChangingSizes() {
        val moov = box("moov", box("mvhd", ByteArray(20)) + box("udta", xyz() + box("name", "keep".toByteArray())))
        val file = write(ftyp, moov, mdat)
        val original = file.readBytes()
        assertStripped(file, original, 1, xyzText, "©xyz")
        val text = String(file.readBytes(), Charsets.ISO_8859_1)
        assertTrue(text.contains("free"))
        assertTrue(text.contains("keep"))
    }

    @Test fun threeGppLociIsBlanked() {
        val moov = box("moov", box("udta", box("loci", "48.85,2.29 Paris".toByteArray())))
        val file = write(ftyp, moov, mdat)
        assertStripped(file, file.readBytes(), 1, "48.85", "loci", "Paris")
    }

    @Test fun trackUdtaLocationIsBlanked() {
        val moov = box("moov", box("trak", box("tkhd", ByteArray(8)) + box("udta", xyz())))
        val file = write(ftyp, moov, mdat)
        assertStripped(file, file.readBytes(), 1, xyzText)
    }

    @Test fun udtaMetaIlstLocationIsBlanked() {
        val ilst = box("ilst", xyz() + box("©nam", "title".toByteArray()))
        val meta = fullBox("meta", box("hdlr", ByteArray(20)) + ilst)
        val moov = box("moov", box("udta", meta))
        val file = write(ftyp, moov, mdat)
        assertStripped(file, file.readBytes(), 1, xyzText)
        assertTrue(String(file.readBytes(), Charsets.ISO_8859_1).contains("title"))
    }

    private fun keyEntry(name: String) = box("mdta", name.toByteArray())
    private fun keys(vararg names: String) = fullBox("keys", int(names.size) + names.map { keyEntry(it) }.reduce { a, b -> a + b })
    private fun item(index: Int, value: String) = int(8 + 16 + value.length) + int(index) + int(16 + value.length) +
        "data".toByteArray() + int(1) + int(0) + value.toByteArray()

    @Test fun quickTimeKeysLocationIsBlankedButOtherKeysStay() {
        val ilst = box(
            "ilst",
            item(1, "Pro-Model") + item(2, "+48.8584+002.2945+035.000/") + item(3, "iPhone"),
        )
        val meta = box("meta", box("hdlr", ByteArray(20)) + keys("com.apple.quicktime.model", "com.apple.quicktime.location.ISO6709", "com.apple.quicktime.software") + ilst)
        val moov = box("moov", meta)
        val file = write(ftyp, moov, mdat)
        val original = file.readBytes()
        assertEquals(1, Mp4LocationStripper.strip(file))
        val text = String(file.readBytes(), Charsets.ISO_8859_1)
        assertEquals(original.size, file.length().toInt())
        assertFalse(text, text.contains("+48.8584"))
        assertTrue(text.contains("iPhone"))
        assertTrue(text.contains("Pro-Model"))
    }

    @Test fun isoMetaWithVersionAndFlagsIsWalkedToo() {
        val ilst = box("ilst", item(1, "+10.0+020.0/"))
        val meta = fullBox("meta", box("hdlr", ByteArray(20)) + keys("com.apple.quicktime.location.ISO6709") + ilst)
        val file = write(ftyp, box("moov", meta), mdat)
        assertStripped(file, file.readBytes(), 1, "+10.0+020.0")
    }

    @Test fun xmpUuidBoxesAreBlankedAtTopLevelAndInsideMoov() {
        val xmpId = byteArrayOf(
            0xBE.toByte(), 0x7A, 0xCF.toByte(), 0xCB.toByte(), 0x97.toByte(), 0xA9.toByte(), 0x42, 0xE8.toByte(),
            0x9C.toByte(), 0x71, 0x99.toByte(), 0x94.toByte(), 0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte(),
        )
        val xmp = box("uuid", xmpId + "<x:xmpmeta><exif:GPSLatitude>48,51.5N</exif:GPSLatitude></x:xmpmeta>".toByteArray())
        val other = box("uuid", ByteArray(16) { 1 } + "keepme".toByteArray())
        val file = write(ftyp, xmp, box("moov", box("mvhd", ByteArray(20)) + xmp), other, mdat)
        assertStripped(file, file.readBytes(), 2, "GPSLatitude", "xmpmeta")
        assertTrue(String(file.readBytes(), Charsets.ISO_8859_1).contains("keepme"))
    }

    @Test fun aBoxWithA64BitSizeIsBlankedWithoutDamagingItsHeader() {
        val big = bigBox("©xyz", xyzText.toByteArray())
        val moov = box("moov", box("udta", big + box("name", "keep".toByteArray())))
        val file = write(ftyp, moov, mdat)
        val before = file.readBytes()
        assertStripped(file, before, 1, xyzText, "©xyz")
        val after = file.readBytes()
        // Size marker and 64-bit length are untouched, the type became free.
        val start = before.indices.first { String(before, it, 4, Charsets.ISO_8859_1) == "©xyz" } - 4
        assertEquals(before.slice(start until start + 4), after.slice(start until start + 4))
        assertEquals(before.slice(start + 8 until start + 16), after.slice(start + 8 until start + 16))
        assertEquals("free", String(after, start + 4, 4, Charsets.ISO_8859_1))
        assertTrue(String(after, Charsets.ISO_8859_1).contains("keep"))
    }

    @Test fun aBigMoovContainingLocationIsWalked() {
        val moov = bigBox("moov", box("udta", xyz()))
        val file = write(ftyp, moov, mdat)
        assertStripped(file, file.readBytes(), 1, xyzText)
    }

    @Test fun malformedStructureThrowsInsteadOfPassingAsClean() {
        // A moov that claims more bytes than the file has.
        val broken = ftyp + int(5000) + "moov".toByteArray() + ByteArray(40)
        val file = write(broken)
        try {
            Mp4LocationStripper.strip(file)
            fail("expected IOException")
        } catch (_: IOException) {
        }
        // A udta child that runs past its parent.
        val bad = write(ftyp, box("moov", box("udta", int(900) + "©xyz".toByteArray(Charsets.ISO_8859_1) + ByteArray(8))))
        try {
            Mp4LocationStripper.strip(bad)
            fail("expected IOException")
        } catch (_: IOException) {
        }
    }

    @Test fun aCleanFileIsLeftAlone() {
        val file = write(ftyp, box("moov", box("mvhd", ByteArray(20)) + box("udta", box("name", "keep".toByteArray()))), mdat)
        val original = file.readBytes()
        assertEquals(0, Mp4LocationStripper.strip(file))
        assertEquals(original.toList(), file.readBytes().toList())
    }
}
