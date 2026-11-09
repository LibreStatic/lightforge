package com.librestatic.lightforge.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTypeSearchTest {
    private fun sql(raw: Boolean, selfie: Boolean, folder: String? = null, limit: Int = 100) =
        libraryTypeQuery(raw, selfie, folder, null, limit)

    @Test fun `raw uses the shared RAW predicate on photos and always hides trash and archive`() {
        val query = sql(raw = true, selfie = false).sql
        assertTrue(query.contains("m.mediaType=1"))
        assertTrue(query.contains(".dng"))
        assertTrue(query.contains("m.isTrashed=0") && query.contains("archived_media"))
        assertFalse(query.contains("selfie"))
        assertTrue(query.endsWith("ORDER BY m.timelineSortMillis DESC, m.mediaStoreId DESC, m.volumeName DESC LIMIT 100"))
    }

    @Test fun `selfie and folder scope combine and bind the folder pattern`() {
        val query = sql(raw = false, selfie = true, folder = "Pictures/%")
        assertTrue(query.sql.contains("LIKE '%selfie%'"))
        assertFalse(query.sql.contains(".dng"))
        assertEquals(1, query.argCount)
    }

    @Test fun `qr joins the stored codes on volume and id while keeping the visibility filters`() {
        val query = libraryTypeQuery(false, false, "Pictures/%", null, 100, qrOnly = true)
        assertTrue(query.sql.contains("EXISTS (SELECT 1 FROM media_qr_codes q WHERE q.volumeName=m.volumeName AND q.mediaStoreId=m.mediaStoreId)"))
        assertTrue(query.sql.contains("m.isAccessible=1 AND m.isTrashed=0") && query.sql.contains("archived_media"))
        assertEquals(1, query.argCount)
        assertFalse(sql(raw = true, selfie = false).sql.contains("media_qr_codes"))
    }

    @Test fun `tag and rating filters bind one argument per tag and the star range`() {
        val query = libraryTypeQuery(
            false, false, null, null, 100,
            annotation = LibraryAnnotationFilter(tags = listOf("trip", "new york"), ratingMin = 4, ratingMax = 5),
        )
        assertEquals(2, Regex("t\\.tag=\\?").findAll(query.sql).count())
        assertTrue(query.sql.contains("COALESCE((SELECT a.rating FROM media_annotations a"))
        assertTrue(query.sql.contains("BETWEEN ? AND ?"))
        assertEquals(4, query.argCount)
        assertFalse(sql(raw = true, selfie = false).sql.contains("media_tags"))
    }

    @Test fun `free text terms match tags or the normalized description and keep the other filters`() {
        val query = libraryTypeQuery(
            false, false, null, null, 100,
            annotation = LibraryAnnotationFilter(textTerms = listOf("beach", "100%"), mediaType = 3, favoriteOnly = true),
        )
        assertEquals(2, Regex("t\\.tag LIKE \\?").findAll(query.sql).count())
        assertEquals(2, Regex("a\\.searchText LIKE \\?").findAll(query.sql).count())
        assertTrue(query.sql.contains("m.mediaType=?") && query.sql.contains("m.isFavorite=1"))
        assertEquals(5, query.argCount)
    }
}
