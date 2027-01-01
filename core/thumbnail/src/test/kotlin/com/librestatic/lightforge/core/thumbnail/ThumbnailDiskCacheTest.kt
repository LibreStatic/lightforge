package com.librestatic.lightforge.core.thumbnail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThumbnailDiskCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun keyChangesWithTheFileAndTheRequestedSize() {
        val base = ThumbnailDiskCache.key("content://media/1", 100, 5, 320, 320)
        assertEquals(base, ThumbnailDiskCache.key("content://media/1", 100, 5, 320, 320))
        assertNotEquals(base, ThumbnailDiskCache.key("content://media/2", 100, 5, 320, 320))
        assertNotEquals(base, ThumbnailDiskCache.key("content://media/1", 101, 5, 320, 320))
        assertNotEquals(base, ThumbnailDiskCache.key("content://media/1", 100, 6, 320, 320))
        assertNotEquals(base, ThumbnailDiskCache.key("content://media/1", 100, 5, 640, 320))
    }

    @Test
    fun trimRemovesTheLeastRecentlyUsedFirst() {
        listOf("old" to 1_000L, "middle" to 2_000L, "new" to 3_000L).forEach { (name, modified) ->
            folder.newFile(name).apply { writeBytes(ByteArray(10)); setLastModified(modified) }
        }
        ThumbnailDiskCache(folder.root, maxBytes = 20).trim()
        assertEquals(setOf("middle", "new"), folder.root.list()!!.toSet())
    }
}
