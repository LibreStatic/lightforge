package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAnnotationMigrationDeviceTest {
    @Test fun fortyToFortyOneAddsTagAndAnnotationTablesKeepingMedia() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "annotation-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 40).use { db ->
                db.execSQL("INSERT INTO media_items(volumeName,mediaStoreId,mediaType,mimeType,sizeBytes,width,height,durationMillis,orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified,isFavorite,isTrashed,isAccessible,lastSeenScanId) VALUES('fixture',1,1,'image/jpeg',100,10,10,0,0,1,1,1000,1,2,0,0,1,1)")
            }
            helper.runMigrationsAndValidate(name, 41, true, GalleryDatabaseFactory.Migration40To41).use { db ->
                db.execSQL("INSERT INTO media_tags VALUES('fixture',1,'trip','Trip')")
                db.execSQL("INSERT INTO media_annotations VALUES('fixture',1,4,'note',5,'note')")
                db.query("SELECT COUNT(*) FROM media_items").use { c -> assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)) }
                db.execSQL("PRAGMA foreign_keys=ON")
                db.execSQL("DELETE FROM media_items")
                db.query("SELECT COUNT(*) FROM media_tags").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
            }
        } finally { check(context.deleteDatabase(name)) }
    }
}
