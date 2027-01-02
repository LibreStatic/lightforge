package com.librestatic.lightforge.core.thumbnail

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GainmapHeaderScanTest {
    @Test
    fun findsNeedleInsideTheReadLength() {
        val data = "xxhdrgm:Version=1yy".toByteArray()
        assertTrue(containsAscii(data, data.size, "hdrgm"))
    }

    @Test
    fun ignoresBytesPastTheReadLength() {
        val data = "xxhdrgm".toByteArray()
        assertFalse(containsAscii(data, 4, "hdrgm"))
        assertFalse(containsAscii(ByteArray(0), 0, "hdrgm"))
    }

    @Test
    fun readsJpegGainmapSegmentsBehindAnyAmountOfMetadata() {
        val padding = Array(5) { segment(0xE2, "ICC_PROFILE".padEnd(65_000, 'x')) }
        assertTrue(advertises(jpeg(*padding, segment(0xE1, "http://ns.adobe.com/xap hdrgm:Version"))))
        assertTrue(advertises(jpeg(*padding, segment(0xE2, "urn:iso:std:iso:ts:21496:-1"))))
        assertTrue(advertises(jpeg(segment(0xE1, "urn:com:apple:photo:2020:aux:hdrgainmap"))))
    }

    @Test
    fun readsAJpegWhosePrimaryOnlyDeclaresTheContainerItem() {
        assertTrue(advertises(jpeg(segment(0xE1, "http://ns.adobe.com/xap Item:Semantic=\"GainMap\""))))
    }

    @Test
    fun plainOrTruncatedJpegStaysSdr() {
        assertFalse(advertises(jpeg(segment(0xE1, "Exif"), segment(0xFE, "hdrgm in a comment"))))
        // Compressed data after the start of scan is not metadata.
        assertFalse(advertises(jpeg() + "hdrgm".toByteArray()))
        assertFalse(advertises(jpeg(segment(0xE1, "hdrgm")).copyOf(8)))
        assertFalse(advertises(ByteArray(0)))
        assertFalse(advertises("GIF89a hdrgm tmap".toByteArray()))
    }

    @Test
    fun findsTheMetaBoxAfterTheImageData() {
        val mdat = box("mdat", ByteArray(700_000))
        assertTrue(advertises(ftyp() + mdat + box("meta", "....infe....tmap".toByteArray())))
        assertTrue(advertises(ftyp() + largeBox("mdat", ByteArray(300_000)) + box("meta", "....tmap".toByteArray())))
        assertTrue(advertises(ftyp() + box("meta", "....aux:hdrgainmap".toByteArray())))
    }

    @Test
    fun findsANameSplitBetweenTwoScanChunks() {
        val body = ByteArray(64 * 1024 + 10)
        "tmap".toByteArray().copyInto(body, 64 * 1024 - 2)
        assertTrue(advertises(ftyp() + box("meta", body)))
    }

    @Test
    fun heifWithoutGainmapItemStaysSdr() {
        assertFalse(advertises(ftyp() + box("meta", "....infe....hvc1".toByteArray()) + box("mdat", "tmap".toByteArray())))
        assertFalse(advertises(ftyp() + box("mdat", "tmap".toByteArray())))
    }

    private fun advertises(file: ByteArray) = advertisesGainmap(ByteArrayInputStream(file))

    private fun jpeg(vararg segments: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        segments.forEach { write(it) }
        write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2))
    }.toByteArray()

    private fun segment(marker: Int, payload: String): ByteArray {
        val length = payload.length + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (length shr 8).toByte(), length.toByte()) + payload.toByteArray()
    }

    private fun ftyp() = box("ftyp", "heic".toByteArray())

    private fun box(type: String, body: ByteArray) = bigEndian(body.size + 8L, 4) + type.toByteArray() + body

    private fun largeBox(type: String, body: ByteArray) =
        bigEndian(1, 4) + type.toByteArray() + bigEndian(body.size + 16L, 8) + body

    private fun bigEndian(value: Long, count: Int) = ByteArray(count) { (value shr 8 * (count - 1 - it)).toByte() }
}
