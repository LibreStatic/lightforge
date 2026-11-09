package com.librestatic.lightforge.core.database

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaAnnotationDaoDeviceTest {
    private lateinit var db: GalleryDatabase
    private val dao get() = db.annotationDao()
    private val volume = "external_primary"

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, GalleryDatabase::class.java).build()
        for (id in 1L..3L) media(id)
    }

    @After fun close() = db.close()

    private fun media(id: Long, volumeName: String = volume) {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO media_items(volumeName,mediaStoreId,mediaType,mimeType,sizeBytes,width,height,durationMillis,orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified,isFavorite,isTrashed,isAccessible,lastSeenScanId) VALUES(?,?,1,'image/jpeg',100,10,10,0,0,1,1,1000,1,2,0,0,1,1)",
            arrayOf<Any>(volumeName, id),
        )
    }

    private fun key(id: Long) = MediaKey(volume, id)

    @Test fun addAndRemoveTagsBatchNormalizeAndIgnoreDuplicatesAndMissingMedia() = runBlocking {
        dao.addTags(listOf(key(1), key(2), key(99)), listOf("  Árbol ", "arbol", "Trip"))
        assertEquals(listOf("arbol", "trip"), dao.tagsOf(volume, 1).map { it.tag })
        assertEquals("Árbol", dao.tagsOf(volume, 1).first().displayTag)
        assertEquals(2, dao.tagsOf(volume, 2).size)
        assertTrue(dao.tagsOf(volume, 99).isEmpty())
        dao.removeTags(listOf(key(1)), listOf("TRIP"))
        assertEquals(listOf("arbol"), dao.observeTags(volume, 1).first().map { it.tag })
        assertEquals(2, dao.tagsOf(volume, 2).size)
    }

    @Test fun batchLargerThanOneChunkStillTagsEveryItem() = runBlocking {
        for (id in 100L..1299L) media(id)
        val keys = (100L..1299L).map(::key)
        dao.addTags(keys, listOf("bulk"))
        assertEquals(keys.size.toLong(), dao.observeTagCounts().first().single { it.tag == "bulk" }.itemCount)
    }

    @Test fun ratingKeepsDescriptionAndZeroWithoutDescriptionRemovesTheRow() = runBlocking {
        dao.setAnnotation(key(1), 3, "  Sunny day ", 10)
        dao.setRating(listOf(key(1), key(2)), 5, 20)
        assertEquals(5, dao.annotationOf(volume, 1)!!.rating)
        assertEquals("Sunny day", dao.observeAnnotation(volume, 1).first()!!.description)
        assertEquals(5, dao.annotationOf(volume, 2)!!.rating)
        dao.setRating(listOf(key(1), key(2)), 0, 30)
        assertEquals("Sunny day", dao.annotationOf(volume, 1)!!.description)
        assertNull(dao.annotationOf(volume, 2))
        dao.clearAnnotation(volume, 1)
        assertNull(dao.annotationOf(volume, 1))
    }

    @Test fun searchFiltersByAllTagsAndRatingRange() = runBlocking {
        dao.addTags(listOf(key(1), key(2)), listOf("trip"))
        dao.addTags(listOf(key(1)), listOf("beach"))
        dao.setRating(listOf(key(1)), 5, 1)
        dao.setRating(listOf(key(2)), 2, 1)
        assertEquals(listOf(1L), dao.idsWithAllTags(volume, listOf(1, 2, 3), listOf("trip", "beach"), 2))
        assertEquals(listOf(1L, 2L), dao.idsWithAllTags(volume, listOf(1, 2, 3), listOf("trip"), 1).sorted())
        assertEquals(listOf(1L), dao.idsWithRating(volume, listOf(1, 2, 3), 4, 5))
        assertEquals(listOf(3L), dao.idsWithRating(volume, listOf(1, 2, 3), 0, 0))
    }

    @Test fun autocompleteCountsTagsMostUsedFirstAndIgnoresTrash() = runBlocking {
        dao.addTags(listOf(key(1), key(2), key(3)), listOf("common"))
        dao.addTags(listOf(key(1)), listOf("rare"))
        db.openHelper.writableDatabase.execSQL("UPDATE media_items SET isTrashed=1 WHERE mediaStoreId=3")
        val counts = dao.observeTagCounts().first()
        assertEquals(listOf("common" to 2L, "rare" to 1L), counts.map { it.tag to it.itemCount })
    }

    @Test fun tagsAndAnnotationSurviveReindexAndGoWithTheRemovedRow() = runBlocking {
        dao.addTags(listOf(key(1)), listOf("keep"))
        dao.setAnnotation(key(1), 4, "note", 1)
        val row = db.libraryDao().media(volume, 1)!!
        db.libraryDao().upsertMedia(listOf(row.copy(generationModified = 50, lastSeenScanId = 9)))
        assertEquals(1, dao.tagsOf(volume, 1).size)
        assertEquals(4, dao.annotationOf(volume, 1)!!.rating)
        db.openHelper.writableDatabase.execSQL("DELETE FROM media_items WHERE mediaStoreId=1")
        assertTrue(dao.tagsOf(volume, 1).isEmpty())
        assertNull(dao.annotationOf(volume, 1))
    }

    @Test fun copyAnnotationsCarriesTagsRatingAndDescription() = runBlocking {
        dao.addTags(listOf(key(1)), listOf("Trip"))
        dao.setAnnotation(key(1), 2, "hello", 7)
        dao.copyAnnotations(key(1), key(2))
        assertEquals(listOf("trip"), dao.tagsOf(volume, 2).map { it.tag })
        assertEquals(2 to "hello", dao.annotationOf(volume, 2)!!.let { it.rating to it.description })
    }
}
