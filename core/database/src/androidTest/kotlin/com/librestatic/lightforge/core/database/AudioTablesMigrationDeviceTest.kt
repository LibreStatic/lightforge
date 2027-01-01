package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioTablesMigrationDeviceTest {
    @Test fun fortySixToFortySevenAddsEmptyAudioTablesAndKeepsTheLibrary() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val name = "audio-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 46).use { db ->
                db.execSQL(
                    "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,displayName,relativePath,sizeBytes,width,height,durationMillis," +
                        "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified," +
                        "isFavorite,isTrashed,isAccessible,lastSeenScanId) " +
                        "VALUES('external_primary',1,1,'IMG 1.jpg','DCIM/',1,1,1,0,0,1,1,1,1,1,1,0,1,1)",
                )
                db.execSQL(
                    "INSERT INTO media_store_checkpoints (volumeName,providerVersion,generation,lastScannedId,scanState,deltaGenerationCursor," +
                        "deltaMediaStoreIdCursor) VALUES('external_primary','v1',7,9,'Complete',0,-1)",
                )
            }
            helper.runMigrationsAndValidate(name, 47, true, GalleryDatabaseFactory.Migration46To47).use { db ->
                fun number(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
                assertEquals(1, number("SELECT COUNT(*) FROM media_items WHERE isFavorite=1 AND isAccessible=1"))
                // Photos and videos are not read again because of this.
                assertEquals(7, number("SELECT generation FROM media_store_checkpoints WHERE scanState='Complete'"))
                assertEquals(0, number("SELECT COUNT(*) FROM audio_items"))
                assertEquals(0, number("SELECT COUNT(*) FROM audio_checkpoints"))
            }
        } finally { check(instrumentation.targetContext.deleteDatabase(name)) }
    }
}
