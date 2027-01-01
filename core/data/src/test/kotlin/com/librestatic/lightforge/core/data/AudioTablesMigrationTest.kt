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

/**
 * Builds the library of version 46 from its exported schema and opens it as the app does. Room compares every
 * table with the entities when it opens, so a migration that leaves anything different fails here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioTablesMigrationTest {
    @Test
    fun aLibraryOfVersion46OpensWithEmptyAudioTablesAndItsPhotos() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val schema = JSONObject(
            File("../database/schemas/com.librestatic.lightforge.core.database.GalleryDatabase/46.json").readText(),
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
            db.version = 46
        }
        val database = GalleryDatabaseFactory.open(context)
        try {
            assertTrue(database.libraryDao().media("external_primary", 1)!!.isFavorite)
            assertEquals(0L, database.audioDao().observeCount(listOf("music")).first())
            assertEquals(48, database.openHelper.readableDatabase.version)
        } finally {
            database.close()
        }
    }
}
