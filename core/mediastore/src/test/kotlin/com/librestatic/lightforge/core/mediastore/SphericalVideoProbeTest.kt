package com.librestatic.lightforge.core.mediastore

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SphericalVideoProbeTest {
    private fun box(type: String, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArrayOutputStream()
        val size = 8 + payload.size
        out.write(byteArrayOf((size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte()))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    private fun sv3d(projection: String = "equi", bounds: List<Long> = listOf(0, 0, 0, 0), stereoMode: Int? = null): ByteArray {
        val proj = box("proj", box("prhd", ByteArray(16)) +
            if (projection == "equi") box("equi", ByteArray(4) + bounds.flatMap { u32(it).toList() }.toByteArray()) else box(projection, ByteArray(8)))
        val svhd = box("svhd", ByteArray(4) + "test".toByteArray() + ByteArray(1))
        val st3d = stereoMode?.let { box("st3d", ByteArray(4) + byteArrayOf(it.toByte())) } ?: ByteArray(0)
        return st3d + box("sv3d", svhd + proj)
    }

    /** trak > mdia > minf > stbl > stsd > avc1 (78-byte visual sample entry header) > [entryChildren]. */
    private fun videoTrak(entryChildren: ByteArray): ByteArray {
        val avc1 = box("avc1", ByteArray(78) + entryChildren)
        val stsd = box("stsd", ByteArray(4) + u32(1) + avc1)
        return box("trak", box("mdia", box("minf", box("stbl", stsd))))
    }

    private fun mp4(moov: ByteArray, mdatBytes: Int = 5000, moovFirst: Boolean = false): ByteArray {
        val ftyp = box("ftyp", "isom".toByteArray() + ByteArray(8))
        val mdat = box("mdat", ByteArray(mdatBytes))
        val m = box("moov", moov)
        return if (moovFirst) ftyp + m + mdat else ftyp + mdat + m
    }

    @Test
    fun readsMonoEquirectangularFromMoovAtTheEnd() {
        val info = SphericalVideoProbe.probe(mp4(videoTrak(sv3d())).asByteSource())
        assertNotNull(info)
        assertEquals(StereoLayout.Mono, info!!.stereo)
        assertEquals(SphereCoverage.Full, info.coverage)
    }

    @Test
    fun readsStereoLayoutAndBounds() {
        val quarter = 1L shl 30 // 0.25
        val info = SphericalVideoProbe.probe(
            mp4(videoTrak(sv3d(bounds = listOf(0, 0, quarter, quarter), stereoMode = 1)), moovFirst = true).asByteSource(),
        )!!
        assertEquals(StereoLayout.TopBottom, info.stereo)
        assertEquals(0.25f, info.coverage.left, 1e-4f)
        assertEquals(0.5f, info.coverage.width, 1e-4f)
        assertEquals(1f, info.coverage.height, 1e-4f)
    }

    @Test
    fun leftRightStereo() {
        val info = SphericalVideoProbe.probe(mp4(videoTrak(sv3d(stereoMode = 2))).asByteSource())!!
        assertEquals(StereoLayout.LeftRight, info.stereo)
    }

    @Test
    fun cubemapAndMeshAreNotSupported() {
        assertNull(SphericalVideoProbe.probe(mp4(videoTrak(sv3d(projection = "cbmp"))).asByteSource()))
    }

    @Test
    fun readsV1XmpFromUuidBox() {
        val xmp = """<rdf:SphericalVideo xmlns:GSpherical="http://ns.google.com/videos/1.0/spherical/">
            <GSpherical:Spherical>true</GSpherical:Spherical><GSpherical:StereoMode>left-right</GSpherical:StereoMode>
            <GSpherical:ProjectionType>equirectangular</GSpherical:ProjectionType></rdf:SphericalVideo>"""
        val uuid = box("uuid", ByteArray(16) + xmp.toByteArray())
        val file = box("ftyp", "isom".toByteArray() + ByteArray(8)) + uuid + box("mdat", ByteArray(100)) + box("moov", box("trak"))
        val info = SphericalVideoProbe.probe(file.asByteSource())!!
        assertEquals(StereoLayout.LeftRight, info.stereo)
    }

    @Test
    fun xmpThatIsNotSphericalIsIgnored() {
        val xmp = """GSpherical:Spherical="false" GSpherical:ProjectionType="equirectangular""""
        val file = box("ftyp", ByteArray(12)) + box("uuid", ByteArray(16) + xmp.toByteArray())
        assertNull(SphericalVideoProbe.probe(file.asByteSource()))
    }

    @Test
    fun plainAndBrokenFilesAreNotSpherical() {
        assertNull(SphericalVideoProbe.probe(mp4(box("trak", box("mdia"))).asByteSource()))
        assertNull(SphericalVideoProbe.probe(ByteArray(0).asByteSource()))
        assertNull(SphericalVideoProbe.probe(ByteArray(40) { 0x7F }.asByteSource()))
    }

    @Test
    fun largeMdatIsHoppedNotRead() {
        val huge = box("ftyp", ByteArray(12)) + box("moov", videoTrak(sv3d()))
        var reads = 0
        val source = object : ByteSource {
            override val size = huge.size.toLong()
            override fun read(offset: Long, length: Int): ByteArray { reads++; return huge.asByteSource().read(offset, length) }
        }
        assertNotNull(SphericalVideoProbe.probe(source))
        assertEquals(true, reads <= 4)
    }

    @Test
    fun markerStringsOutsideSampleEntriesAreIgnored() {
        val fake = "sv3d proj equi st3d GSpherical:Spherical=\"true\"".toByteArray()
        val moov = box("udta", box("titl", fake)) + box("meta", ByteArray(4) + box("ilst", fake)) + videoTrak(box("avcC", fake))
        val file = box("ftyp", ByteArray(12)) + box("mdat", fake + sv3d()) + box("moov", moov)
        assertNull(SphericalVideoProbe.probe(file.asByteSource()))
    }

    @Test
    fun sv3dNestedOutsideASampleEntryIsIgnored() {
        // sv3d directly under trak or under udta is not where the spec puts it.
        assertNull(SphericalVideoProbe.probe(mp4(box("trak", sv3d())).asByteSource()))
        assertNull(SphericalVideoProbe.probe(mp4(box("udta", sv3d())).asByteSource()))
    }

}
