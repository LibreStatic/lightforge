package com.librestatic.lightforge.core.data

import android.database.sqlite.SQLiteDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** As [AudioTablesMigrationTest], from the library of version 47, the one of build 252. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerItemsMigrationTest {
    @Test
    fun aLibraryOfVersion47OpensWithNoServerPhotosAndEverythingItHad() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val schema = JSONObject(
            File("../database/schemas/com.librestatic.lightforge.core.database.GalleryDatabase/47.json").readText(),
        ).getJSONObject("database")
        val path = context.getDatabasePath(GalleryDatabaseFactory.DatabaseName).also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                fun create(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", entity.getString("tableName")))
                create(entity.getString("createSql"))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) create(indices.getJSONObject(j).getString("createSql"))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL(
                "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,displayName,relativePath,sizeBytes,width,height,durationMillis," +
                    "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified," +
                    "isFavorite,isTrashed,isAccessible,lastSeenScanId) " +
                    "VALUES('external_primary',1,1,'IMG 1.jpg','DCIM/',1,1,1,0,0,1,1,1,1,1,1,0,1,1)",
            )
            db.execSQL("INSERT INTO archived_media (volumeName,mediaStoreId,archivedAtMillis) VALUES('external_primary',1,7)")
            // A memory and a face, whose tables are made again without the key that only let in photos of the device.
            db.execSQL("INSERT INTO moments VALUES('m','AUTO','VISIBLE','v',1,2,'Trip','AUTO',0,1,1,0)")
            db.execSQL("INSERT INTO moment_members VALUES('m',0,'external_primary',1,1,'AUTO',1.0)")
            db.execSQL("INSERT INTO moment_covers VALUES('m','external_primary',1,1)")
            db.execSQL("INSERT INTO face_detection_runs VALUES('external_primary',1,1,'v',1,5)")
            db.execSQL("INSERT INTO detected_faces VALUES('external_primary',1,0,'v',1,2,3,4,1,2,3,4,0,0,0,0.9,'[]')")
            db.execSQL("INSERT INTO document_annotations VALUES('external_primary',1,'Receipt',5)")
            db.execSQL("INSERT INTO memory_person_exclusions VALUES('r','c','v','Ana',1)")
            db.execSQL("INSERT INTO memory_person_sources VALUES('r','external_primary',1)")
            db.version = 47
        }
        val database = GalleryDatabaseFactory.open(context)
        try {
            assertEquals(48, database.openHelper.readableDatabase.version)
            assertTrue(database.libraryDao().media("external_primary", 1)!!.isFavorite)
            database.openHelper.readableDatabase.query("SELECT archivedAtMillis FROM archived_media").use {
                assertTrue(it.moveToFirst())
                assertEquals(7L, it.getLong(0))
            }
            assertEquals(0L, database.serverItemsDao().observeCount().first())
            assertTrue(database.serverItemsDao().sources().isEmpty())

            val db = database.openHelper.writableDatabase
            fun text(sql: String) = db.query(sql).use { if (it.moveToFirst()) it.getString(0) else null }
            assertEquals("Trip", text("SELECT title FROM moments"))
            assertEquals("m1", text("SELECT momentId || mediaStoreId FROM moment_members"))
            assertEquals("m1", text("SELECT momentId || mediaStoreId FROM moment_covers"))
            assertEquals("5", text("SELECT completedAtMillis FROM face_detection_runs"))
            assertEquals("0.9", text("SELECT qualityScore FROM detected_faces"))
            assertEquals("Receipt", text("SELECT category FROM document_annotations"))
            assertEquals("r", text("SELECT ruleId FROM memory_person_sources"))
            assertEquals(null, text("PRAGMA foreign_key_check"))
            for (index in listOf("index_moment_member_key", "index_moment_member_order", "index_moment_cover_key", "index_face_run_version")) {
                assertEquals(index, text("SELECT name FROM sqlite_master WHERE type='index' AND name='$index'"))
            }
            // Without the key, a photo that leaves the device still takes with it what was known about it.
            db.execSQL("DELETE FROM media_items")
            for (table in listOf("moment_members", "moment_covers", "face_detection_runs", "detected_faces", "document_annotations", "memory_person_sources")) {
                assertEquals(table, "0", text("SELECT COUNT(*) FROM $table"))
            }
        } finally {
            database.close()
        }
    }
}
