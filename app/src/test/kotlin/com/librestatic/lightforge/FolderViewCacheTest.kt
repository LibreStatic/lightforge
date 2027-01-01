package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FolderViewCacheTest {
    @get:Rule val files = TemporaryFolder()

    private fun request(bucket: Long, sort: AlbumSort = AlbumSort.NewestFirst) =
        AlbumRequest(AlbumKey.Physical("external_primary", bucket), AlbumMediaFilter.All, sort)

    private fun media(id: Long) = TimelineMedia(
        key = MediaKey("external_primary", id), kind = MediaKind.Image, generationModified = 1,
        timelineSortMillis = id, width = 10, height = 10, durationMillis = 0, displayName = "IMG_$id.jpg",
    )

    private val days = listOf(TimelineDayBucket(1, 2))

    @Test fun aFolderIsReadBackOnlyForItselfItsFilterAndItsOrder() {
        val cache = FolderViewCache(files.root, usable = { true })
        cache.save(request(1), listOf(media(1), media(2)), days)
        val again = FolderViewCache(files.root, usable = { true })
        assertEquals(listOf(media(1), media(2)), again.read(request(1))?.rows)
        assertEquals(days, again.read(request(1))?.days)
        assertNull(again.read(request(2)))
        assertNull(again.read(request(1, AlbumSort.OldestFirst)))
        assertNull(again.read(request(1).copy(filter = AlbumMediaFilter.entries.first { it != AlbumMediaFilter.All })))
    }

    @Test fun whatIsRemovedEmptiedOrNoLongerAllowedIsNotKept() {
        var allowed = true
        val cache = FolderViewCache(files.root, usable = { allowed })
        cache.save(request(1), listOf(media(1)), days)
        cache.save(request(2), listOf(media(2)), days)
        cache.forget(setOf(media(1).key))
        assertNull(cache.read(request(1)))
        cache.save(request(2), emptyList(), emptyList())
        assertNull(cache.read(request(2)))
        cache.save(request(3), listOf(media(3)), days)
        allowed = false
        assertNull(cache.read(request(3)))
        allowed = true
        assertNull(cache.read(request(3)))
    }

    @Test fun aPhotoMovedAwayIsNotWrittenAgainByAScreenThatStillHoldsIt() {
        val cache = FolderViewCache(files.root, usable = { true })
        cache.save(request(1), listOf(media(1), media(2)), days)
        cache.forget(setOf(media(1).key))
        cache.save(request(1), listOf(media(1), media(2)), days)
        assertNull(cache.read(request(1)))
        assertEquals(emptyList<String>(), savedText().filter { "IMG_1.jpg" in it })
        // Refused or undone: it is kept again.
        cache.allow(setOf(media(1).key))
        cache.save(request(1), listOf(media(1), media(2)), days)
        assertEquals(2, cache.read(request(1))?.rows?.size)
    }

    @Test fun aFolderThatIsNoLongerShownKeepsNothing() {
        val cache = FolderViewCache(files.root, usable = { true })
        cache.save(request(1), listOf(media(1)), days)
        cache.save(request(12), listOf(media(12)), days)
        cache.retainFolders(setOf("external_primary" to 12L))
        assertNull(cache.read(request(1)))
        assertEquals(1, cache.read(request(12))?.rows?.size)
        FolderViewCache.clearAll(files.root)
        assertNull(cache.read(request(12)))
    }

    private fun savedText() = files.root.walk().filter { it.isFile }.map { it.readText(Charsets.ISO_8859_1) }.toList()

    @Test fun onlySoManyFoldersAndPhotosAreKeptAndNoAlbumsTheUserMade() {
        val cache = FolderViewCache(files.root, usable = { true })
        for (bucket in 1L..60L) cache.save(request(bucket), (1L..400L).map(::media), days)
        assertEquals(FolderViewCache.MaxFolders, files.root.resolve("folder-views").listFiles()!!.size)
        assertEquals(FolderViewCache.MaxRows, cache.read(request(60))!!.rows.size)
        val own = AlbumRequest(AlbumKey.Virtual(1), AlbumMediaFilter.All, AlbumSort.NewestFirst)
        cache.save(own, listOf(media(1)), days)
        assertNull(cache.read(own))
    }
}
