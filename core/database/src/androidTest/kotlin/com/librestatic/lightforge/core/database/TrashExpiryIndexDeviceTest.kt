package com.librestatic.lightforge.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrashExpiryIndexDeviceTest {
    private val firstTrashSql =
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 1
        ORDER BY COALESCE(dateExpiresSeconds, 9223372036854775807) ASC, mediaStoreId ASC, volumeName ASC
        LIMIT 20
        """
            .trimIndent()

    private val trashPageAfterSql =
        """
        SELECT * FROM media_items
        WHERE isAccessible = 1 AND isTrashed = 1 AND (
            COALESCE(dateExpiresSeconds, 9223372036854775807) > ? OR
            (COALESCE(dateExpiresSeconds, 9223372036854775807) = ?
                AND mediaStoreId > ?) OR
            (COALESCE(dateExpiresSeconds, 9223372036854775807) = ?
                AND mediaStoreId = ? AND volumeName > ?)
        )
        ORDER BY COALESCE(dateExpiresSeconds, 9223372036854775807) ASC, mediaStoreId ASC, volumeName ASC
        LIMIT 20
        """
            .trimIndent()

    @Test
    fun freshInstallAddsTrashExpiryIndexAndKeepsItAfterReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "trash-expiry-index-fresh-${UUID.randomUUID()}.db"
        try {
            val db = GalleryDatabaseFactory.open(context, name)
            try {
                val sqlite = db.openHelper.readableDatabase
                assertTrue(hasExpiryIndex(sqlite))
                assertTrashPlans(sqlite)
            } finally {
                db.close()
            }
            val reopened = GalleryDatabaseFactory.open(context, name)
            try {
                val sqlite = reopened.openHelper.readableDatabase
                assertTrue(hasExpiryIndex(sqlite))
                assertTrashPlans(sqlite)
            } finally {
                reopened.close()
            }
        } finally {
            check(context.deleteDatabase(name))
        }
    }

    @Test
    fun existingVersion37DatabaseAddsTrashExpiryIndexOnOpenWithoutMigration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "trash-expiry-index-existing-${UUID.randomUUID()}.db"
        val helper = MigrationTestHelper(instrumentation, GalleryDatabase::class.java)
        try {
            helper.createDatabase(name, 37).use { db ->
                assertFalse(hasExpiryIndex(db))
                assertEquals(37, userVersion(db))
            }
            val db = GalleryDatabaseFactory.open(context, name)
            try {
                val sqlite = db.openHelper.readableDatabase
                assertTrue(hasExpiryIndex(sqlite))
                assertTrashPlans(sqlite)
            } finally {
                db.close()
            }
            val reopened = GalleryDatabaseFactory.open(context, name)
            try {
                val sqlite = reopened.openHelper.readableDatabase
                assertTrue(hasExpiryIndex(sqlite))
                assertTrashPlans(sqlite)
            } finally {
                reopened.close()
            }
        } finally {
            check(context.deleteDatabase(name))
        }
    }

    @Test
    fun migrationValidatesRoomSchemaAndReinstallsTheExpressionIndex() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "trash-expiry-index-migration-${UUID.randomUUID()}.db"
        try {
            MigrationTestHelper(instrumentation, GalleryDatabase::class.java).createDatabase(name, 36).use {
                TrashExpiryIndexSchema.install(it)
                assertTrue(hasExpiryIndex(it))
            }
            val db = GalleryDatabaseFactory.open(context, name)
            try {
                val sqlite = db.openHelper.readableDatabase
                assertTrue(hasExpiryIndex(sqlite))
                assertTrashPlans(sqlite)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun assertTrashPlans(db: SupportSQLiteDatabase) {
        val plans = listOf(
            "firstTrashPage" to plan(db, firstTrashSql),
            "trashPageAfter" to plan(
                db,
                trashPageAfterSql,
                100L, 100L, 1L, 100L, 1L, "external_primary",
            ),
        )
        for ((query, details) in plans) {
            val text = details.joinToString("\n")
            assertTrue(
                "$query should use ${TrashExpiryIndexSchema.Name}: $text",
                text.contains("USING INDEX ${TrashExpiryIndexSchema.Name}"),
            )
            assertFalse("$query should use the index order without sorting: $text", text.contains("TEMP B-TREE"))
        }
    }

    private fun plan(db: SupportSQLiteDatabase, sql: String, vararg args: Any): List<String> {
        val fullSql = "EXPLAIN QUERY PLAN $sql"
        val cursor =
            if (args.isEmpty()) db.query(fullSql)
            else db.query(fullSql, arrayOf<Any>(*args))
        return cursor.use { c ->
            buildList { while (c.moveToNext()) add(c.getString(3)) }
        }
    }

    private fun hasExpiryIndex(db: SupportSQLiteDatabase): Boolean =
        db.query(
            "SELECT 1 FROM sqlite_master WHERE type='index' AND name=?",
            arrayOf<Any>(TrashExpiryIndexSchema.Name),
        ).use { it.moveToFirst() }

    private fun userVersion(db: SupportSQLiteDatabase): Int =
        db.query("PRAGMA user_version").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }
}
