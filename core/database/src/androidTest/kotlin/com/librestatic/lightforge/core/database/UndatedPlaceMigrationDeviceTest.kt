package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class UndatedPlaceMigrationDeviceTest {
    @Test fun fortyFourToFortyFiveMovesOnlyUndatedOlderFiles() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val name = "undated-place-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 44).use { db ->
                fun item(id: Int, taken: String, modified: Long, sort: Long) = db.execSQL(
                    "INSERT INTO media_items (volumeName,mediaStoreId,mediaType,sizeBytes,width,height,durationMillis," +
                        "orientationDegrees,dateTakenMillis,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis," +
                        "generationAdded,generationModified,isFavorite,isTrashed,isAccessible,lastSeenScanId) " +
                        "VALUES('external_primary',$id,1,1,1,1,0,0,$taken,$Added,$modified,$sort,1,1,0,0,1,1)",
                )
                item(1, "NULL", Older, Added * 1000)
                item(2, "NULL", Added + 5, Added * 1000)
                item(3, "NULL", 315532800, Added * 1000)
                item(4, "5000", Older, 5000)
                item(5, "NULL", Older, 7000)
                item(6, "NULL", Older, Added * 1000)
                db.execSQL("INSERT INTO portable_timeline_overrides VALUES('external_primary',6,1,${Added * 1000},NULL)")
            }
            helper.runMigrationsAndValidate(name, 45, true, GalleryDatabaseFactory.Migration44To45).use { db ->
                val places = db.query("SELECT timelineSortMillis FROM media_items ORDER BY mediaStoreId")
                    .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
                assertEquals(listOf(Older * 1000, Added * 1000, Added * 1000, 5000L, 7000L, Added * 1000), places)
            }
        } finally { check(instrumentation.targetContext.deleteDatabase(name)) }
    }

    private companion object {
        const val Added = 1_790_000_000L
        const val Older = 1_500_000_000L
    }
}
