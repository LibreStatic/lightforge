package com.librestatic.lightforge.feature.places

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.junit.Assert.*
import org.junit.Test

class BundledBasemapTest {
    private val asset = File("src/main/assets/places/basemap/world-z5.pmtiles")

    private fun pack(
        id: String,
        bounds: PlaceBounds = PlaceBounds.World,
        maxZoom: Int = 10,
        format: OfflineMapFormat = OfflineMapFormat.PMTilesVector,
        installedAt: Long = 1,
    ) =
        OfflineMapPackage(id, id, "$id.pmtiles", format, 1, "", bounds, 0, maxZoom, "protomaps-v4", "", installedAt, "local")

    @Test
    fun noPackCoversThePoint() {
        val far = pack("a", PlaceBounds(10.0, 10.0, 20.0, 20.0))
        assertNull(bestOfflineMapFor(listOf(far), -34.0, -58.0))
        assertNull(bestOfflineMapFor(emptyList(), 0.0, 0.0))
    }

    @Test
    fun onlyCoveringPacksAreConsidered() {
        val near = pack("near", PlaceBounds(-59.0, -35.0, -58.0, -34.0), maxZoom = 8)
        val far = pack("far", PlaceBounds(10.0, 10.0, 20.0, 20.0), maxZoom = 15)
        assertEquals("near", bestOfflineMapFor(listOf(far, near), -34.5, -58.5)?.id)
    }

    @Test
    fun highestMaxZoomWins() {
        val low = pack("low", maxZoom = 5, installedAt = 9)
        val high = pack("high", maxZoom = 14, installedAt = 1)
        assertEquals("high", bestOfflineMapFor(listOf(low, high), 1.0, 1.0)?.id)
    }

    @Test
    fun tiesPreferVectorThenNewest() {
        val raster = pack("raster", format = OfflineMapFormat.PMTilesRaster, installedAt = 9)
        val vector = pack("vector", installedAt = 1)
        assertEquals("vector", bestOfflineMapFor(listOf(raster, vector), 1.0, 1.0)?.id)
        val newer = pack("newer", installedAt = 5)
        assertEquals("newer", bestOfflineMapFor(listOf(vector, newer), 1.0, 1.0)?.id)
    }

    @Test
    fun bundledAssetMatchesDeclaredPack() {
        val p = BundledBasemap.pack
        assertEquals(p.bytes, asset.length())
        val digest = MessageDigest.getInstance("SHA-256")
        asset.inputStream().use { i ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = i.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        assertEquals(p.sha256, digest.digest().joinToString("") { "%02x".format(it) })
    }

    // OfflineMapValidator needs org.json, which is not available in plain unit tests, so the
    // PMTiles v3 header and metadata are read directly.
    @Test
    fun bundledHeaderMatchesDeclaredPack() {
        val p = BundledBasemap.pack
        val header = ByteArray(127)
        asset.inputStream().use { it.readNBytes(header, 0, 127) }
        assertEquals("PMTiles", String(header, 0, 7, Charsets.US_ASCII))
        assertEquals(3, header[7].toInt())
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, header[99].toInt()) // MVT vector tiles
        assertEquals(p.minZoom, header[100].toInt())
        assertEquals(p.maxZoom, header[101].toInt())
        fun e7(at: Int) = buf.getInt(at) / 1e7
        assertEquals(p.bounds.west, e7(102), 1e-6)
        assertEquals(p.bounds.south, e7(106), 1e-6)
        assertEquals(p.bounds.east, e7(110), 1e-6)
        assertEquals(p.bounds.north, e7(114), 1e-6)
        val offset = buf.getLong(24)
        val length = buf.getLong(32).toInt()
        val raw = java.io.RandomAccessFile(asset, "r").use { f ->
            ByteArray(length).also { f.seek(offset); f.readFully(it) }
        }
        val json =
            if (header[97].toInt() == 2) GZIPInputStream(raw.inputStream()).readBytes() else raw
        val text = String(json, Charsets.UTF_8)
        listOf("water", "roads", "places").forEach { assertTrue(text.contains("\"$it\"")) }
        assertEquals("protomaps-v4", p.schema)
    }

    @Test
    fun bundledPackIsNotAJournalId() {
        assertFalse(OfflineMapCatalog.validId(BundledBasemap.pack.id))
    }
}
