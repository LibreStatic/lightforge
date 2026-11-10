package com.librestatic.lightforge.core.mediastore

import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoSphereProbeTest {
    private fun xmp(body: String) =
        """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">$body</rdf:RDF></x:xmpmeta>"""

    private fun jpeg(xmpPacket: String?, exifPadding: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        if (exifPadding > 0) {
            val len = exifPadding + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()))
            out.write(ByteArray(exifPadding))
        }
        if (xmpPacket != null) {
            val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1) + xmpPacket.toByteArray()
            val len = payload.size + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()))
            out.write(payload)
        }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2, 1, 2, 3))
        return out.toByteArray()
    }

    private val fullSphere = xmp(
        """<rdf:Description xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"
            GPano:UsePanoramaViewer="True" GPano:ProjectionType="equirectangular"
            GPano:FullPanoWidthPixels="8000" GPano:FullPanoHeightPixels="4000"
            GPano:CroppedAreaImageWidthPixels="8000" GPano:CroppedAreaImageHeightPixels="4000"
            GPano:CroppedAreaLeftPixels="0" GPano:CroppedAreaTopPixels="0" GPano:PoseHeadingDegrees="90.5"/>""",
    )

    @Test
    fun readsFullSphereFromJpegAttributes() {
        val info = PhotoSphereProbe.probe(jpeg(fullSphere))!!
        assertEquals(8000, info.fullWidth)
        assertEquals(90.5f, info.headingDegrees)
        assertTrue(info.coverage.isFull)
    }

    @Test
    fun readsElementForm() {
        val packet = xmp(
            """<rdf:Description xmlns:GPano="http://ns.google.com/photos/1.0/panorama/">
                <GPano:ProjectionType>equirectangular</GPano:ProjectionType>
                <GPano:FullPanoWidthPixels>6000</GPano:FullPanoWidthPixels></rdf:Description>""",
        )
        val info = PhotoSphereProbe.probe(jpeg(packet))
        assertNotNull(info)
        assertEquals(6000, info!!.fullWidth)
        assertTrue(info.coverage.isFull) // incomplete size set -> full sphere
    }

    @Test
    fun partialPanoramaCoverage() {
        val packet = xmp(
            """<rdf:Description xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"
            GPano:ProjectionType="equirectangular" GPano:FullPanoWidthPixels="10000" GPano:FullPanoHeightPixels="5000"
            GPano:CroppedAreaImageWidthPixels="5000" GPano:CroppedAreaImageHeightPixels="1000"
            GPano:CroppedAreaLeftPixels="2500" GPano:CroppedAreaTopPixels="2000"/>""",
        )
        val coverage = PhotoSphereProbe.probe(jpeg(packet))!!.coverage
        assertFalse(coverage.isFull)
        assertEquals(0.25f, coverage.left, 1e-6f)
        assertEquals(0.4f, coverage.top, 1e-6f)
        assertEquals(0.5f, coverage.width, 1e-6f)
        assertEquals(0.2f, coverage.height, 1e-6f)
    }

    @Test
    fun otherProjectionsAreNotSpheres() {
        val packet = xmp("""<rdf:Description xmlns:GPano="x" GPano:ProjectionType="cylindrical"/>""")
        assertNull(PhotoSphereProbe.probe(jpeg(packet)))
    }

    @Test
    fun usePanoramaViewerFalseIsNotASphere() {
        val packet = xmp("""<rdf:Description xmlns:GPano="x" GPano:ProjectionType="equirectangular" GPano:UsePanoramaViewer="False"/>""")
        assertNull(PhotoSphereProbe.probe(jpeg(packet)))
    }

    @Test
    fun plainJpegAndNoXmpAreNotSpheres() {
        assertNull(PhotoSphereProbe.probe(jpeg(null)))
        assertNull(PhotoSphereProbe.probe(jpeg(xmp("""<rdf:Description xmp:Rating="3"/>"""))))
        assertNull(PhotoSphereProbe.probe(ByteArray(0)))
    }

    @Test
    fun twoToOneAspectAloneNeverMarksASphere() {
        // Dimensions are not part of the probe input at all; only the declaration counts.
        val packet = xmp("""<rdf:Description xmp:CreatorTool="x" exif:PixelXDimension="4000" exif:PixelYDimension="2000"/>""")
        assertNull(PhotoSphereProbe.probe(jpeg(packet)))
    }

    @Test
    fun skipsLeadingSegmentsAndToleratesTruncation() {
        val bytes = jpeg(fullSphere, exifPadding = 30_000)
        assertNotNull(PhotoSphereProbe.probe(bytes))
        // Cut in the middle of the XMP segment: the attributes before the cut still parse.
        val cut = bytes.size - 100
        assertNotNull(PhotoSphereProbe.probe(bytes, cut))
    }

    @Test
    fun readsPacketFromNonJpegContainer() {
        val heic = ByteArray(40) + fullSphere.toByteArray() + ByteArray(100)
        assertNotNull(PhotoSphereProbe.probe(heic))
    }

    @Test
    fun streamProbeReadsOnlyTheHeader() {
        val big = jpeg(fullSphere) + ByteArray(1_000_000)
        val stream = ByteArrayInputStream(big)
        assertNotNull(PhotoSphereProbe.probe(stream))
        assertTrue(stream.available() >= 1_000_000 - PhotoSphereProbe.HeaderBytes)
    }

    @Test
    fun garbageDoesNotThrow() {
        assertNull(PhotoSphereProbe.probe(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0, 1)))
    }
}
