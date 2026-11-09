package com.librestatic.lightforge.core.mediastore

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XmpJpegTest {
    private val sig = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF); out.write(marker)
        val len = payload.size + 2
        out.write(len shr 8); out.write(len and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    private fun jpeg(vararg segments: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        segments.forEach(out::write)
        // SOS header, entropy data containing a stuffed FF00 and a fake APP1-looking pair, then EOI.
        out.write(segment(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0)))
        out.write(byteArrayOf(0x11, 0xFF.toByte(), 0x00, 0xFF.toByte(), 0xE1.toByte(), 0x22))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun xmpSegment(xml: String) = segment(0xE1, sig + xml.toByteArray(Charsets.UTF_8))
    private val jfif = segment(0xE0, "JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000".toByteArray(Charsets.ISO_8859_1))
    private val exif = segment(0xE1, "Exif\u0000\u0000II*\u0000".toByteArray(Charsets.ISO_8859_1))
    private val comment = segment(0xFE, "hello".toByteArray())

    private fun embedded(source: ByteArray, a: XmpAnnotations) =
        (XmpJpeg.embed(source, a) as XmpEmbedResult.Embedded)

    private fun assertWellFormed(packet: ByteArray) {
        val text = String(packet, Charsets.UTF_8)
        val xml = text.substringAfter("?>").substringBeforeLast("<?xpacket").trim()
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }

    @Test fun createsANewSegmentAfterJfifAndExifAndKeepsEverythingElseVerbatim() {
        val source = jpeg(jfif, exif, comment)
        val result = embedded(source, XmpAnnotations(4, listOf("beach", "été"), "Summer <&> \"day\""))
        assertNull(result.previousPacket)
        val out = result.bytes
        val expectedPrefix = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + jfif + exif
        assertArrayEquals(expectedPrefix, out.copyOfRange(0, expectedPrefix.size))
        // Comment segment and the scan data are untouched at the end.
        val tail = comment + source.copyOfRange(2 + jfif.size + exif.size + comment.size, source.size)
        assertArrayEquals(tail, out.copyOfRange(out.size - tail.size, out.size))
        val packet = XmpJpeg.packetOf(out)!!
        assertWellFormed(packet)
        assertEquals(XmpAnnotations(4, listOf("beach", "été"), "Summer <&> \"day\""), XmpJpeg.read(out))
        assertEquals(0xE1, out[expectedPrefix.size + 1].toInt() and 0xFF)
    }

    @Test fun mergesIntoAnExistingPacketAndPreservesOtherPropertiesAndPadding() {
        val existing = """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="uuid:1" xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:tiff="http://ns.adobe.com/tiff/1.0/" xmp:Rating="2" xmp:CreatorTool="Cam 9" tiff:Make="ACME">
<dc:subject><rdf:Bag><rdf:li>old</rdf:li></rdf:Bag></dc:subject>
<dc:creator><rdf:Seq><rdf:li>Ana</rdf:li></rdf:Seq></dc:creator>
<dc:description><rdf:Alt><rdf:li xml:lang="x-default">old text</rdf:li></rdf:Alt></dc:description>
</rdf:Description></rdf:RDF></x:xmpmeta>
                    
<?xpacket end="w"?>"""
        val source = jpeg(jfif, xmpSegment(existing), comment)
        val result = embedded(source, XmpAnnotations(5, listOf("a", "b"), "new"))
        assertArrayEquals(existing.toByteArray(), result.previousPacket)
        val packet = String(XmpJpeg.packetOf(result.bytes)!!, Charsets.UTF_8)
        assertWellFormed(packet.toByteArray())
        for (kept in listOf("xmp:CreatorTool=\"Cam 9\"", "tiff:Make=\"ACME\"", "<dc:creator><rdf:Seq><rdf:li>Ana</rdf:li></rdf:Seq></dc:creator>", "rdf:about=\"uuid:1\"")) {
            assertTrue(kept, packet.contains(kept))
        }
        assertTrue(!packet.contains("old text") && !packet.contains(">old<") && !packet.contains("xmp:Rating=\"2\""))
        assertTrue(packet.trimEnd().endsWith("<?xpacket end=\"w\"?>"))
        assertEquals(XmpAnnotations(5, listOf("a", "b"), "new"), XmpJpeg.read(result.bytes))
        // Only the XMP segment changed: the comment and scan data after it are byte for byte the same.
        val tail = comment + source.copyOfRange(source.size - (source.size - 2 - jfif.size - xmpSegment(existing).size - comment.size), source.size)
        assertArrayEquals(tail, result.bytes.copyOfRange(result.bytes.size - tail.size, result.bytes.size))
    }

    @Test fun mergingEmptyAnnotationsRemovesTheThreePropertiesButKeepsTheRest() {
        val existing = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmlns:dc="http://purl.org/dc/elements/1.1/"><xmp:Rating>3</xmp:Rating><xmp:Label>Red</xmp:Label><dc:subject><rdf:Bag><rdf:li>x</rdf:li></rdf:Bag></dc:subject></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val result = embedded(jpeg(xmpSegment(existing)), XmpAnnotations(0, emptyList(), ""))
        val packet = String(XmpJpeg.packetOf(result.bytes)!!, Charsets.UTF_8)
        assertWellFormed(packet.toByteArray())
        assertTrue(packet.contains("<xmp:Label>Red</xmp:Label>"))
        assertTrue(!packet.contains("Rating") && !packet.contains("subject"))
        assertNull(XmpJpeg.read(result.bytes)?.takeIf { it.rating != 0 || it.tags.isNotEmpty() || it.description.isNotEmpty() })
    }

    @Test fun honoursNonStandardPrefixes() {
        val existing = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:b="http://ns.adobe.com/xap/1.0/" b:Rating="1"/></rdf:RDF></x:xmpmeta>"""
        val result = embedded(jpeg(xmpSegment(existing)), XmpAnnotations(3, emptyList(), ""))
        val packet = String(XmpJpeg.packetOf(result.bytes)!!, Charsets.UTF_8)
        assertTrue(!packet.contains("b:Rating"))
        assertEquals(3, XmpJpeg.read(result.bytes)!!.rating)
    }

    @Test fun withPacketRestoresTheOriginalBytesExactly() {
        val existing = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"></rdf:RDF></x:xmpmeta>"
        val withXmp = jpeg(jfif, xmpSegment(existing), comment)
        val without = jpeg(jfif, exif, comment)
        for (source in listOf(withXmp, without)) {
            val changed = embedded(source, XmpAnnotations(2, listOf("t"), "d"))
            val restored = XmpJpeg.withPacket(changed.bytes, changed.previousPacket) as XmpEmbedResult.Embedded
            assertArrayEquals(source, restored.bytes)
        }
    }

    @Test fun refusesNonJpegTruncatedExtendedAndOversizedInputs() {
        val a = XmpAnnotations(1, emptyList(), "")
        fun reason(bytes: ByteArray) = (XmpJpeg.embed(bytes, a) as XmpEmbedResult.Refused).reason
        assertEquals(XmpRefusal.NotJpeg, reason(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertEquals(XmpRefusal.NotJpeg, reason(ByteArray(0)))
        val good = jpeg(jfif)
        assertEquals(XmpRefusal.Malformed, reason(good.copyOf(good.size - 20).copyOf(12)))
        val extension = segment(0xE1, "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(40))
        assertEquals(XmpRefusal.ExtendedXmp, reason(jpeg(xmpSegment("<rdf:RDF></rdf:RDF>"), extension)))
        assertEquals(XmpRefusal.Malformed, reason(jpeg(xmpSegment("<rdf:RDF></rdf:RDF>"), xmpSegment("<rdf:RDF></rdf:RDF>"))))
        assertEquals(XmpRefusal.Malformed, reason(jpeg(xmpSegment("not xml at all"))))
        val huge = XmpAnnotations(1, listOf("x".repeat(70_000)), "")
        assertEquals(XmpRefusal.PacketTooLarge, (XmpJpeg.embed(jpeg(jfif), huge) as XmpEmbedResult.Refused).reason)
        // A refusal leaves the caller's bytes alone.
        assertNotNull(XmpJpeg.embed(good, a) as? XmpEmbedResult.Embedded)
    }

    @Test fun controlCharactersAreDroppedAndBlankTagsSkipped() {
        val result = embedded(jpeg(jfif), XmpAnnotations(0, listOf("  ", "a\u0001b", "c"), "line\u0000x"))
        assertWellFormed(XmpJpeg.packetOf(result.bytes)!!)
        assertEquals(XmpAnnotations(0, listOf("ab", "c"), "linex"), XmpJpeg.read(result.bytes))
    }
}
