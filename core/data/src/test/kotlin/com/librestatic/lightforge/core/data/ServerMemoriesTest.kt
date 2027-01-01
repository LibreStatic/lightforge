package com.librestatic.lightforge.core.data

import androidx.room.Room
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaLabelEntity
import com.librestatic.lightforge.core.database.MediaLabelRunEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.ServerVolume
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Memories with photos of servers. Nothing here has a server at hand: all of it comes from what is already known. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerMemoriesTest {
    private var time = 1_700_000_000_000L
    private val day = 1_600_000_000_000L
    private val hour = 3_600_000L
    private val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), GalleryDatabase::class.java)
        .allowMainThreadQueries().build()
    private val items = ServerItemsRepository(database) { time }
    private val moments = MomentRepository(database) { time }

    @After fun close() = database.close()

    private suspend fun photos(names: List<String>, taken: ((Int) -> Long)?) {
        items.begin("nas", "/p", "address:1")
        items.saveFolder("nas", "/p", names.map { ServerFile(it, false, "image/jpeg", 10, day) }, whole = false)
        if (taken != null) names.forEachIndexed { index, name -> date(name, taken(index)) }
    }

    private suspend fun date(name: String, millis: Long) {
        val item = database.serverItemsDao().item("nas", "/p", name)!!
        database.openHelper.writableDatabase.execSQL(
            "UPDATE server_items SET dateTakenMillis=?,timelineSortMillis=? WHERE itemId=?", arrayOf<Any>(millis, millis, item.itemId),
        )
    }

    private suspend fun onDevice(ids: LongRange, at: (Long) -> Long) = database.libraryDao().upsertMedia(
        ids.map {
            MediaItemEntity("external_primary", it, 1, "image/jpeg", "IMG_$it.jpg", 100, 4000, 3000, 0, 0, at(it), 1, 1, at(it),
                1, 1, 99, "Camera", "DCIM/Camera/", false, false, true, 1)
        },
    )

    private suspend fun only() = moments.summaries().first().single()

    private suspend fun volumes() = moments.members(only().moment.momentId).map { it.media.volumeName }

    @Test fun oneMemoryHasThePhotosOfThePhoneAndOfTheServer() = runBlocking {
        onDevice(1L..4L) { day + it * hour }
        photos((1..4).map { "s$it.jpg" }) { day + it * hour + hour / 2 }
        moments.generate()
        val volumes = volumes()
        assertEquals(4, volumes.count { it == ServerVolume })
        assertEquals(4, volumes.count { it == "external_primary" })
        assertEquals(8L, only().memberCount.toLong())
    }

    @Test fun aPetSearchListsThePhotosOfBothKindsFromNewestToOldest() = runBlocking {
        onDevice(1L..7L) { day + it * hour }
        photos((1..7).map { "s$it.jpg" }) { day + it * hour }
        val dao = database.libraryDao()
        val servers = (1..7).map { database.serverItemsDao().item("nas", "/p", "s$it.jpg")!!.itemId }
        for (key in (1L..7L).map { MediaKey("external_primary", it) } + servers.map { MediaKey(ServerVolume, it) }) {
            dao.replaceLabelResult(
                MediaLabelRunEntity(key.volumeName, key.mediaStoreId, 1, "v", 1),
                listOf(MediaLabelEntity(key.volumeName, key.mediaStoreId, "dog", "Dog", 0.9f, "v")),
            )
        }
        database.serverItemsDao().setMissing(listOf(servers.first()), 5)
        val cursor = PetSearchCursor(dao, database.annotationDao(), "dog", "dog", emptyList(), pageSize = 3)
        val hits = buildList { do { val page = cursor.nextPage(); addAll(page.hits) } while (!page.isTerminal) }
        assertEquals(13, hits.map { it.key }.distinct().size)
        assertEquals(13, hits.size)
        assertEquals(6, hits.count { it.key.volumeName == ServerVolume })
        assertEquals(hits.map { it.timelineSortMillis }.sortedDescending(), hits.map { it.timelineSortMillis })
    }

    @Test fun manyPhotosOfBothKindsAreAllSeenOnce() = runBlocking {
        onDevice(1L..300L) { day + it * 60_000 }
        photos((1..300).map { "s$it.jpg" }) { day + it * 60_000L }
        assertEquals(600L, moments.generate(pageSize = 64).processedItems)
    }

    @Test fun aDateOfTheFileIsNotADateOfThePhoto() = runBlocking {
        photos((1..12).map { "s$it.jpg" }, taken = null)
        moments.generate()
        assertTrue(moments.summaries().first().isEmpty())
    }

    @Test fun aMemoryOfServerPhotosAloneOpensAndCanBeEdited() = runBlocking {
        photos((1..8).map { "s$it.jpg" }) { day + it * hour }
        moments.generate()
        val memory = only()
        val cover = MediaKey(memory.coverVolumeName!!, memory.coverMediaStoreId!!)
        assertEquals(ServerVolume, cover.volumeName)
        assertNotNull(moments.browserCover(cover).first())
        val editor = MomentEditRepository(database) { time }
        val draft = editor.open(memory.moment.momentId)!!
        assertEquals(8, draft.sources.size)
        val kept = draft.sources.map { it.key }
        assertEquals(MomentEditResult.Saved, editor.save(MomentEditRequest(memory.moment.momentId, "Trip", kept, kept.drop(1), kept[1], false)))
        assertEquals(7, moments.members(memory.moment.momentId).size)
    }

    @Test fun whatIsHiddenFromPhotosIsHiddenHereAndComesBack() = runBlocking {
        photos((1..8).map { "s$it.jpg" }) { day + it * hour }
        moments.generate()
        val id = only().moment.momentId
        moments.save(id)
        items.show(setOf("nas"), emptySet()) { _, _ -> false }
        assertTrue(moments.members(id).isEmpty())
        // Not even after the time that other hidden photos are kept.
        time += ServerItemsRepository.KeptMissingMillis * 2
        items.finish("nas", "/p", "r", seen = setOf("/p"), unread = emptySet())
        items.saveFolder("nas", "/p", (1..8).map { ServerFile("s$it.jpg", false, "image/jpeg", 10, day) }, whole = true)
        assertEquals(8, moments.members(id).size)
    }

    @Test fun anArchivedPhotoIsNotInMemories() = runBlocking {
        photos((1..8).map { "s$it.jpg" }) { day + it * hour }
        moments.generate()
        val id = only().moment.momentId
        items.setArchived(listOf(moments.members(id).first().media.mediaStoreId), true)
        assertEquals(7, moments.members(id).size)
    }

    @Test fun aPhotoThatIsGoneLeavesItsMemories() = runBlocking {
        onDevice(1L..4L) { day + it * hour }
        photos((1..4).map { "s$it.jpg" }) { day + it * hour + hour / 2 }
        moments.generate()
        val id = only().moment.momentId
        val server = database.momentDao().allMembers(id).first { it.volumeName == ServerVolume }
        database.serverItemsDao().delete(server.mediaStoreId)
        database.openHelper.writableDatabase.execSQL("DELETE FROM media_items WHERE mediaStoreId=1")
        assertEquals(6, database.momentDao().allMembers(id).size)
        assertNull(database.momentDao().manualSource(ServerVolume, server.mediaStoreId))
    }

    @Test fun datesThatArriveOneByOneDoNotStartTheSearchAgain() = runBlocking {
        photos((1..8).map { "s$it.jpg" }, taken = null)
        moments.generate()
        val before = database.momentDiscoveryDao().discoveryRevision()
        (1..8).forEach { date("s$it.jpg", day + it * hour) }
        assertEquals(before, database.momentDiscoveryDao().discoveryRevision())
        assertNotNull("the next look takes them all", moments.generateIfNeeded())
        assertEquals(8, moments.members(only().moment.momentId).size)
        assertNull(moments.generateIfNeeded())
        val item = moments.members(only().moment.momentId).first().media.mediaStoreId
        items.newPictures(listOf(item), better = true)
        assertNull("a better picture changes nothing here", moments.generateIfNeeded())
        assertFalse(moments.summaries().first().isEmpty())
    }
}
