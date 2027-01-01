package com.librestatic.lightforge.core.database

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The home screen widgets read photos stored with the volume names the library really uses. */
@RunWith(AndroidJUnit4::class)
class WidgetQueriesDeviceTest {
    private fun insert(db: SupportSQLiteDatabase, id: Long, sort: Long, volume: String, type: Int = 1, trashed: Int = 0) =
        db.execSQL(
            "INSERT INTO media_items(volumeName,mediaStoreId,mediaType,sizeBytes,width,height,durationMillis," +
                "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded," +
                "generationModified,isFavorite,isTrashed,isAccessible,lastSeenScanId) " +
                "VALUES(?,?,?,1,1,1,0,0,1,1,?,1,1,0,?,1,1)",
            arrayOf<Any?>(volume, id, type, sort, trashed),
        )

    @Test
    fun theDayCoverComesFromInternalStorageOrAMemoryCard() {
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        try {
            val db = database.openHelper.writableDatabase
            insert(db, 1, 1_000, "external_primary")
            insert(db, 2, 1_500, "external_primary", trashed = 1)
            insert(db, 3, 1_600, "external_primary", type = 3)
            insert(db, 4, 5_000, "1234-ABCD")
            val dao = database.libraryDao()
            assertEquals(1L, dao.widgetHighlightCoverId(0, 2_000))
            assertEquals(4L, dao.widgetHighlightCoverId(4_000, 6_000))
            assertNull(dao.widgetHighlightCoverId(2_000, 4_000))
        } finally {
            database.close()
        }
    }

    /** Inserts a row filling every column not in [values] with 1 or an empty text, whatever the table needs. */
    private fun fill(db: SupportSQLiteDatabase, table: String, values: Map<String, Any?>) {
        val row = linkedMapOf<String, Any?>()
        db.query("PRAGMA table_info($table)").use { columns ->
            while (columns.moveToNext()) {
                val name = columns.getString(1)
                row[name] = if (name in values) values[name] else if (columns.getString(2) == "TEXT") "" else 1
            }
        }
        db.execSQL(
            "INSERT INTO $table(${row.keys.joinToString()}) VALUES(${row.keys.joinToString { "?" }})",
            row.values.toTypedArray(),
        )
    }

    private fun face(db: SupportSQLiteDatabase, media: Long, cluster: String, similarity: Double, cropLeft: Int) {
        val key = mapOf<String, Any?>("volumeName" to "external_primary", "mediaStoreId" to media, "faceOrdinal" to 0)
        fill(db, "detected_faces", key + ("cropLeftPermille" to cropLeft))
        fill(db, "person_memberships", key + mapOf("clusterId" to cluster, "similarity" to similarity))
    }

    @Test
    fun peopleWithoutANameCanBeChosenByTheirClearestFace() {
        val database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GalleryDatabase::class.java,
        ).build()
        try {
            val db = database.openHelper.writableDatabase
            // Only the rows the widget reads are written; the face analysis tables they hang from are not.
            db.execSQL("PRAGMA foreign_keys=OFF")
            (1L..5L).forEach { insert(db, it, it, "external_primary", trashed = if (it == 5L) 1 else 0) }
            fun person(id: String, name: String?, hidden: Int = 0) = fill(db, "person_clusters",
                mapOf("clusterId" to id, "displayName" to name, "algorithmVersion" to "v", "isHidden" to hidden))
            person("many", null); person("ana", "Ana"); person("blank", " "); person("hidden", null, 1); person("trashed", null)
            face(db, 1, "many", 0.5, 100); face(db, 2, "many", 0.9, 200)
            face(db, 3, "ana", 0.9, 300); face(db, 4, "blank", 0.9, 400); face(db, 5, "trashed", 0.9, 500)
            val dao = database.personDao()
            assertEquals(
                listOf(WidgetPersonChoiceRow("ana", "Ana", 1), WidgetPersonChoiceRow("many", null, 2),
                    WidgetPersonChoiceRow("blank", null, 1)),
                dao.widgetPeople("v", 10),
            )
            assertEquals(2L, dao.widgetPersonFace("many")?.mediaStoreId)
            assertEquals(200, dao.widgetPersonFace("many")?.cropLeftPermille)
            assertNull(dao.widgetPersonFace("trashed"))
            assertEquals(WidgetPersonRow("blank", null), dao.widgetPerson("blank", "v"))
            assertNull(dao.widgetPerson("hidden", "v"))
        } finally {
            database.close()
        }
    }
}
