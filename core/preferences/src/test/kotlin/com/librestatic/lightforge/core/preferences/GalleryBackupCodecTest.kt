package com.librestatic.lightforge.core.preferences

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryBackupCodecTest {
    @Test fun `round trips settings and favorite fingerprints`() {
        val favorite = FavoriteBackupRecord(
            "external_primary", 42L, "image", "photo.jpg", "image/jpeg",
            1234L, 50_000L, 60L, "DCIM/Camera/",
        )
        val decoded = GalleryBackupCodec.decode(
            GalleryBackupCodec.encode(JSONObject().put("schemaVersion", 1), listOf(favorite), 7L),
        )

        assertEquals(1, decoded.settings.getInt("schemaVersion"))
        assertEquals(listOf(favorite), decoded.favorites)
    }

    @Test fun `accepts legacy settings-only export`() {
        val legacy = JSONObject().put("schemaVersion", 1).put("playback", JSONObject())
        val decoded = GalleryBackupCodec.decode(legacy)
        assertTrue(decoded.favorites.isEmpty())
        assertEquals(legacy, decoded.settings)
    }

    @Test fun `ignores malformed favorite records`() {
        val root = GalleryBackupCodec.encode(JSONObject(), emptyList())
        root.getJSONArray("favorites").put(JSONObject().put("mediaKind", "document"))
        assertTrue(GalleryBackupCodec.decode(root).favorites.isEmpty())
    }

    @Test
    fun theSettingsOfACompleteBackupStillReadWithTheServersBesideThem() {
        val servers = org.json.JSONObject().put("version", 1).put("servers", org.json.JSONArray())
        val settings = org.json.JSONObject("""{"schemaVersion":1,"playback":{}}""")
        val text = GalleryBackupCodec.settingsWithServers(settings, servers)
        // What versions without this part do with it: read the fields they know and nothing else.
        val plain = GalleryBackupCodec.settingsWithServers(org.json.JSONObject("""{"schemaVersion":1,"playback":{}}"""), null)
        assertEquals(
            PortablePreferencesCodec.decode(plain.toByteArray()).values,
            PortablePreferencesCodec.decode(text.toByteArray()).values,
        )
        assertEquals(1, GalleryBackupCodec.parse(text).getJSONObject(GalleryBackupCodec.RemoteServersKey).getInt("version"))
    }

    @Test
    fun countsWhatASettingsFileHolds() {
        val favorite = FavoriteBackupRecord("external_primary", 1L, "image", "a.jpg", "image/jpeg", 2L, null, 3L, null)
        val remote = JSONObject("""{"servers":[{"id":"a"}],"albums":[{"id":"x"},{"id":"y"}]}""")
        val text = GalleryBackupCodec.encode(JSONObject(), listOf(favorite), 1L, remote).toString()

        assertEquals(GalleryBackupCounts(servers = 1, albums = 2, favorites = 1), GalleryBackupCodec.count(text))
        assertEquals(GalleryBackupCounts(0, 0, 0), GalleryBackupCodec.count("""{"schemaVersion":1}"""))
    }
}