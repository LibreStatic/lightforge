package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.feature.photos.PhotosSort
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteSortTest {
    private fun file(path: String, size: Long, modified: Long) =
        RemoteMediaRef("server", RemotePath(path.split('/')), size, modified, MediaKind.Image)

    /** As a folder is read: newest first. */
    private val media = listOf(file("a 10.jpg", 5, 40), file("A 2.jpg", 9, 30), file("a 001.jpg", 1, 20), file("b.jpg", 7, 10))

    private fun names(sort: RemoteMediaSort) = visibleMedia(media, emptySet(), sort).map { it.name }

    @Test fun filesFollowEveryOrder() {
        assertEquals(listOf("a 10.jpg", "A 2.jpg", "a 001.jpg", "b.jpg"), names(RemoteMediaSort.Newest))
        assertEquals(names(RemoteMediaSort.Newest).reversed(), names(RemoteMediaSort.Oldest))
        assertEquals(listOf("a 001.jpg", "A 2.jpg", "a 10.jpg", "b.jpg"), names(RemoteMediaSort.Name))
        assertEquals(names(RemoteMediaSort.Name).reversed(), names(RemoteMediaSort.NameDescending))
        assertEquals(listOf("a 001.jpg", "a 10.jpg", "A 2.jpg", "b.jpg"), names(RemoteMediaSort.NameExact))
        assertEquals(names(RemoteMediaSort.NameExact).reversed(), names(RemoteMediaSort.NameExactDescending))
        assertEquals(listOf("A 2.jpg", "b.jpg", "a 10.jpg", "a 001.jpg"), names(RemoteMediaSort.Largest))
        assertEquals(names(RemoteMediaSort.Largest).reversed(), names(RemoteMediaSort.Smallest))
        // The viewer asks again and has to get the same order.
        assertEquals(names(RemoteMediaSort.Random), names(RemoteMediaSort.Random))
        assertEquals(names(RemoteMediaSort.Newest).toSet(), names(RemoteMediaSort.Random).toSet())
    }

    @Test fun foldersFollowTheOrderOfTheFiles() {
        val folders = listOf("Trip 10" to 3L, "trip 2" to 1L, "Trip 1" to 2L).map { (name, date) -> RemoteItem(name, true, 0, date) }
        fun names(sort: RemoteMediaSort) = folders.foldersInOrder(sort).map { it.name }
        assertEquals(listOf("Trip 1", "trip 2", "Trip 10"), names(RemoteMediaSort.Name))
        assertEquals(listOf("Trip 10", "trip 2", "Trip 1"), names(RemoteMediaSort.NameDescending))
        assertEquals(listOf("Trip 1", "Trip 10", "trip 2"), names(RemoteMediaSort.NameExact))
        assertEquals(listOf("Trip 10", "Trip 1", "trip 2"), names(RemoteMediaSort.Newest))
        assertEquals(listOf("trip 2", "Trip 1", "Trip 10"), names(RemoteMediaSort.Oldest))
        assertEquals(names(RemoteMediaSort.Name), names(RemoteMediaSort.Largest))
    }

    @Test fun allFilesFollowEveryOrderAndOnlyDatesHaveHeadings() {
        val all = listOf(file("t/a 10.jpg", 5, 40), file("t/b/1.jpg", 9, 30), file("t 2/a 2.jpg", 1, 20), file("t/z.jpg", 7, 10))
        for (sort in PhotosSort.entries) {
            val timeline = RemoteTimeline.of(all, RemoteLibraryView(sort = sort), ZoneOffset.UTC)
            assertEquals("$sort", all.toSet(), timeline.refs.toSet())
            // Every photo is found again where it is, which the viewer relies on.
            for (ref in all) assertEquals("$sort", timeline.refs, timeline.around(ref, 10))
        }
        fun order(sort: PhotosSort) = RemoteTimeline.of(all, RemoteLibraryView(sort = sort), ZoneOffset.UTC).refs.map { it.path.segments.joinToString("/") }
        assertEquals(listOf("t/a 10.jpg", "t/z.jpg", "t/b/1.jpg", "t 2/a 2.jpg"), order(PhotosSort.Folder))
        assertEquals(order(PhotosSort.Folder).reversed(), order(PhotosSort.FolderDescending))
        assertEquals(listOf("t/z.jpg", "t 2/a 2.jpg", "t/b/1.jpg", "t/a 10.jpg"), order(PhotosSort.LeastRecentlyModified))
        assertEquals(order(PhotosSort.Largest).reversed(), order(PhotosSort.Smallest))
    }

    @Test
    fun byDateTakenTheFileOnlyCountsWhenThePhotoDoesNotSayIt() {
        val taken = RemoteTaken(mapOf(media[0] to 1L, media[1] to 2L))
        fun names(sort: RemoteMediaSort) = visibleMedia(media, emptySet(), sort, taken).map { it.name }
        val oldest = names(RemoteMediaSort.TakenOldest)
        assertEquals(listOf(media[0].name, media[1].name), oldest.take(2))
        assertEquals(oldest.reversed(), names(RemoteMediaSort.TakenNewest))
        assertEquals(visibleMedia(media, emptySet(), RemoteMediaSort.Newest, sorted = null), visibleMedia(media, emptySet(), RemoteMediaSort.TakenNewest))
    }

    @Test
    fun theMenusOnlyHaveWhatTheServerCanDo() {
        assertEquals(false, PhotosSort.Random in offeredPhotoSorts(RemoteProtocol.SFTP))
        assertEquals(PhotosSort.entries, offeredPhotoSorts(RemoteProtocol.SMB))
        val offered = offeredPhotoSorts(RemoteProtocol.SFTP)
        assertEquals(PhotosSort.Name, PhotosSort.Folder.nearest(offered))
        assertEquals(PhotosSort.Newest, PhotosSort.Random.nearest(offered))
        assertEquals(false, RemoteMediaSort.TakenNewest in folderSorts(sftp = false))
        assertEquals(false, RemoteMediaSort.Random in folderSorts(sftp = true))
    }
}
