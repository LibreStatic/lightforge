package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class SortKeyMigrationDeviceTest {
    @Test fun fortyFiveToFortySixGivesEveryItemItsSortKeys() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val name = "sort-key-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 45).use { db ->
                for ((id, file) in listOf(1 to "'IMG 10.jpg'", 2 to "'IMG 2.jpg'", 3 to "NULL", 4 to "'Árbol 007.jpg'")) db.execSQL(
                    "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,displayName,relativePath,sizeBytes,width,height,durationMillis," +
                        "orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified," +
                        "isFavorite,isTrashed,isAccessible,lastSeenScanId) " +
                        "VALUES('external_primary',$id,1,$file,'DCIM/',1,1,1,0,0,1,1,1,1,1,0,0,1,1)",
                )
            }
            helper.runMigrationsAndValidate(name, 46, true, GalleryDatabaseFactory.Migration45To46).use { db ->
                fun ids(order: String) = db.query("SELECT mediaStoreId FROM media_items ORDER BY $order")
                    .use { c -> buildList { while (c.moveToNext()) add(c.getInt(0)) } }
                assertEquals(listOf(3, 4, 2, 1), ids("nameSortKey"))
                assertEquals(listOf(3, 4, 2, 1), ids("pathSortKey"))
            }
        } finally { check(instrumentation.targetContext.deleteDatabase(name)) }
    }
}
