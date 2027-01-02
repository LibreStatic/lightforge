package com.librestatic.lightforge.core.database

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StorageBreakdownDeviceTest {
    private fun insert(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        id: Long,
        type: Int,
        size: Long,
        name: String,
        path: String,
        mime: String? = null,
        trashed: Int = 0,
        accessible: Int = 1,
    ) {
        db.execSQL(
            "INSERT INTO media_items(volumeName,mediaStoreId,mediaType,mimeType,displayName,sizeBytes,width,height," +
                "durationMillis,orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis," +
                "generationAdded,generationModified,bucketId,bucketDisplayName,relativePath,isFavorite,isTrashed," +
                "isAccessible,lastSeenScanId) VALUES('external_primary',?,?,?,?,?,1,1,0,0,1,1,1,1,1,1,?,?,0,?,?,1)",
            arrayOf<Any?>(id, type, mime, name, size, path.trimEnd('/').substringAfterLast('/'), path, trashed, accessible),
        )
    }

    @Test
    fun everyAccessibleItemLandsInExactlyOneCategory() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        try {
            val db = database.openHelper.writableDatabase
            insert(db, 1, 1, 10, "a.jpg", "DCIM/Camera/", "image/jpeg")
            insert(db, 2, 3, 100, "b.mp4", "DCIM/Camera/", "video/mp4")
            insert(db, 3, 1, 5, "Screenshot_1.png", "Pictures/Screenshots/", "image/png")
            insert(db, 4, 1, 40, "c.dng", "DCIM/Camera/", "image/x-adobe-dng")
            insert(db, 5, 1, 7, "d.jpg", "DCIM/Camera/", "image/jpeg", trashed = 1)
            insert(db, 6, 1, 999, "hidden.jpg", "Hidden/", "image/jpeg", accessible = 0)
            insert(db, 7, 1, 3, "note.jpg", "Documents/", "image/jpeg")
            // A screenshot the user also filed as a document stays a screenshot.
            insert(db, 8, 1, 2, "Screenshot_2.png", "Pictures/Screenshots/", "image/png")
            db.execSQL("INSERT INTO document_annotations VALUES('external_primary',7,'Note',1)")
            db.execSQL("INSERT INTO document_annotations VALUES('external_primary',8,'Note',1)")
            val rows = database.libraryDao().storageBreakdown().first().associateBy { it.category }
            assertEquals(10L, rows.getValue("Photos").totalBytes)
            assertEquals(100L, rows.getValue("Videos").totalBytes)
            assertEquals(7L, rows.getValue("Screenshots").totalBytes)
            assertEquals(40L, rows.getValue("Raw").totalBytes)
            assertEquals(7L, rows.getValue("Trash").totalBytes)
            assertEquals(3L, rows.getValue("Documents").totalBytes)
            assertEquals(7L, rows.values.sumOf { it.itemCount })
        } finally {
            database.close()
        }
    }

    @Test
    fun biggestFoldersAreOrderedByBytesAndSkipTrashAndHiddenRows() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        try {
            val db = database.openHelper.writableDatabase
            insert(db, 1, 1, 10, "a.jpg", "Small/")
            insert(db, 2, 1, 50, "b.jpg", "Big/")
            insert(db, 3, 1, 60, "c.jpg", "Big/")
            insert(db, 4, 1, 999, "d.jpg", "Trashed/", trashed = 1)
            insert(db, 5, 1, 999, "e.jpg", "Gone/", accessible = 0)
            val rows = database.libraryDao().biggestFolders(5).first()
            assertEquals(listOf("Big/", "Small/"), rows.map { it.relativePath })
            assertEquals(110L, rows.first().totalBytes)
            assertEquals(2L, rows.first().itemCount)
            assertTrue(rows.size == 2)
        } finally {
            database.close()
        }
    }
}
