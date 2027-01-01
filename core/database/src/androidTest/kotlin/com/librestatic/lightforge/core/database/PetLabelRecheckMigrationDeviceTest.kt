package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class PetLabelRecheckMigrationDeviceTest {
    @Test fun fortyThreeToFortyFourQueuesOnlyPhotosWithADogOrACat() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val name = "pet-label-recheck-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 43).use { db ->
                for (id in 1..3) db.execSQL("INSERT INTO media_label_runs VALUES('external_primary',$id,1,'labels',1)")
                for ((id, label) in listOf(1 to "dog", 1 to "grass", 2 to "cat", 3 to "bird")) {
                    db.execSQL("INSERT INTO media_labels VALUES('external_primary',$id,'$label','$label',0.9,'labels')")
                }
            }
            helper.runMigrationsAndValidate(name, 44, true, GalleryDatabaseFactory.Migration43To44).use { db ->
                fun rows(sql: String) = db.query(sql).use { c -> buildList { while (c.moveToNext()) add("${c.getInt(0)} ${c.getString(1)}") } }
                assertEquals(
                    listOf("1 labels:recheck", "2 labels:recheck", "3 labels"),
                    rows("SELECT mediaStoreId,modelVersion FROM media_label_runs ORDER BY mediaStoreId"),
                )
                assertEquals(
                    listOf("1 labels:recheck", "1 labels:recheck", "2 labels:recheck", "3 labels"),
                    rows("SELECT mediaStoreId,modelVersion FROM media_labels ORDER BY mediaStoreId"),
                )
            }
        } finally { check(instrumentation.targetContext.deleteDatabase(name)) }
    }
}
