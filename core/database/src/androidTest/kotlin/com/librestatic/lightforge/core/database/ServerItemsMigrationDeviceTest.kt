package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerItemsMigrationDeviceTest {
    @Test fun fortySevenToFortyEightAddsEmptyServerTablesAndKeepsTheLibrary() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val name = "server-items-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 47).use { db ->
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
                db.execSQL("INSERT INTO moments VALUES('m','AUTO','VISIBLE','v',1,2,'Trip','AUTO',0,1,1,0)")
                db.execSQL("INSERT INTO moment_members VALUES('m',0,'external_primary',1,1,'AUTO',1.0)")
                db.execSQL("INSERT INTO moment_covers VALUES('m','external_primary',1,1)")
                db.execSQL("INSERT INTO face_detection_runs VALUES('external_primary',1,1,'v',1,5)")
                db.execSQL("INSERT INTO detected_faces VALUES('external_primary',1,0,'v',1,2,3,4,1,2,3,4,0,0,0,0.9,'[]')")
                db.execSQL("INSERT INTO document_annotations VALUES('external_primary',1,'Receipt',5)")
                db.execSQL("INSERT INTO memory_person_exclusions VALUES('r','c','v','Ana',1)")
                db.execSQL("INSERT INTO memory_person_sources VALUES('r','external_primary',1)")
            }
            helper.runMigrationsAndValidate(name, 48, true, GalleryDatabaseFactory.Migration47To48).use { db ->
                fun number(sql: String) = db.query(sql).use { it.moveToFirst(); it.getInt(0) }
                assertEquals(1, number("SELECT COUNT(*) FROM media_items WHERE isFavorite=1 AND isAccessible=1"))
                // Photos and videos are not read again because of this.
                assertEquals(7, number("SELECT generation FROM media_store_checkpoints WHERE scanState='Complete'"))
                assertEquals(0, number("SELECT COUNT(*) FROM server_items"))
                assertEquals(0, number("SELECT COUNT(*) FROM server_sources"))
                // Made again without the key to the photos of the device, with their rows.
                val rebuilt = listOf(
                    "moment_members", "moment_covers", "face_detection_runs", "detected_faces", "document_annotations", "memory_person_sources",
                )
                for (table in rebuilt) assertEquals(table, 1, number("SELECT COUNT(*) FROM $table"))
                db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
                // And a photo that leaves the device still takes them with it, down to the faces.
                db.execSQL("PRAGMA foreign_keys=ON")
                db.execSQL("DELETE FROM media_items")
                for (table in rebuilt) assertEquals(table, 0, number("SELECT COUNT(*) FROM $table"))
            }
        } finally { check(instrumentation.targetContext.deleteDatabase(name)) }
    }
}
