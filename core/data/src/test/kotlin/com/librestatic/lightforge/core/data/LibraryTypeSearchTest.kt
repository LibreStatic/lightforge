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
}
