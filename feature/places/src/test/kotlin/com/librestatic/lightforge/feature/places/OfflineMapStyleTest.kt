package com.librestatic.lightforge.feature.places

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfflineMapStyleTest {
    private val pack = BundledBasemap.pack
    private val file = File("/data/user/0/app/files/offline-maps-bundled/${pack.fileName}")

    @Test
    fun defaultsKeepTheExistingStyle() {
        val plain = OfflineMapStyle.json(pack, file, false, 0x112233, 0xffffff)
        assertEquals(plain, OfflineMapStyle.json(pack, file, false, 0x112233, 0xffffff, null, true))
        val layers = JSONObject(plain).getJSONArray("layers")
        assertTrue((0 until layers.length()).any { layers.getJSONObject(it).getString("id") == "photo-count" })
    }

    @Test
    fun embedsPhotosAndCanOmitTheCountLabel() {
        val photos =
            JSONObject()
                .put("type", "FeatureCollection")
                .put("features", org.json.JSONArray())
                .put("marker", "seeded")
                .toString()
        val style =
            JSONObject(
                OfflineMapStyle.json(pack, file, true, 0x112233, 0xffffff, photos, countLabel = false)
            )
        assertEquals("seeded", style.getJSONObject("sources").getJSONObject("photos").getJSONObject("data").getString("marker"))
        val layers = style.getJSONArray("layers")
        val ids = (0 until layers.length()).map { layers.getJSONObject(it).getString("id") }
        assertTrue("photo-pins" in ids)
        assertFalse("photo-count" in ids)
    }

    @Test
    fun mapLabelsAskForTheAppLanguageThenEnglishThenTheLocalName() {
        fun label(language: String): String {
            val layers = JSONObject(OfflineMapStyle.json(pack, file, false, 0, 0, language = language)).getJSONArray("layers")
            return (0 until layers.length()).map { layers.getJSONObject(it) }.single { it.getString("id") == "place-labels" }
                .getJSONObject("layout").getJSONArray("text-field").toString()
        }
        assertEquals("""["coalesce",["get","name:es"],["get","name:en"],["get","name"]]""", label("es"))
        assertEquals("""["coalesce",["get","name:en"],["get","name"]]""", label("en"))
    }

    @Test
    fun bundledPackStyleIsLocalOnly() {
        OfflineMapStyle.requireLocal(OfflineMapStyle.json(pack, file, false, 0, 0))
    }

    @Test
    fun bundledFileIsAcceptedByTheValidator() {
        val found = OfflineMapValidator.inspect(File("src/main/assets/places/basemap/world-z5.pmtiles"))
        assertEquals(pack.format, found.format)
        assertEquals(pack.schema, found.schema)
        assertEquals(pack.minZoom, found.minZoom)
        assertEquals(pack.maxZoom, found.maxZoom)
        assertEquals(pack.bounds.west, found.bounds.west, 1e-6)
        assertEquals(pack.bounds.north, found.bounds.north, 1e-6)
        assertEquals(pack.attribution, found.attribution)
    }
}
