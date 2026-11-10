package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumFolderMigrationDeviceTest {
    @Test fun fortyTwoToFortyThreeAddsFolderTablesKeepingVirtualAlbums() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "album-folder-migration-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 42).use { db ->
                db.execSQL("INSERT INTO virtual_albums(albumId,name,normalizedName,createdAtMillis,updatedAtMillis) VALUES(7,'Trips','trips',1,1)")
            }
            helper.runMigrationsAndValidate(name, 43, true, GalleryDatabaseFactory.Migration42To43).use { db ->
                db.query("SELECT COUNT(*) FROM virtual_albums").use { c -> assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)) }
                db.execSQL("INSERT INTO album_folders(folderId,parentFolderId,name,normalizedName,createdAtMillis,updatedAtMillis) VALUES(1,NULL,'F','f',1,1)")
                db.execSQL("INSERT INTO album_folders(folderId,parentFolderId,name,normalizedName,createdAtMillis,updatedAtMillis) VALUES(2,1,'G','g',1,1)")
                db.execSQL("INSERT INTO album_folder_members VALUES('V','',7,2)")
                db.execSQL("PRAGMA foreign_keys=ON")
                db.execSQL("DELETE FROM album_folders WHERE folderId=1")
                db.query("SELECT COUNT(*) FROM album_folder_members").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
                db.query("SELECT COUNT(*) FROM virtual_albums").use { c -> assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)) }
            }
        } finally { check(context.deleteDatabase(name)) }
    }
}
