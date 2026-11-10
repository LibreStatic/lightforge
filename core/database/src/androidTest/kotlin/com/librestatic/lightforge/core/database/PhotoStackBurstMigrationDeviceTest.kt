package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoStackBurstMigrationDeviceTest {
    @Test fun fortyOneToFortyTwoKeepsStacksAsUserOwned() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "burst-stack-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 41).use { db ->
                db.execSQL("INSERT INTO photo_stacks(stackId,title,coverVolumeName,coverMediaStoreId,revision,createdAtMillis,updatedAtMillis) VALUES('s1',NULL,'fixture',1,'r',1,1)")
            }
            helper.runMigrationsAndValidate(name, 42, true, GalleryDatabaseFactory.Migration41To42).use { db ->
                db.query("SELECT origin,burstKey FROM photo_stacks WHERE stackId='s1'").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("user", c.getString(0))
                    assertTrue(c.isNull(1))
                }
            }
        } finally { check(context.deleteDatabase(name)) }
    }
}
