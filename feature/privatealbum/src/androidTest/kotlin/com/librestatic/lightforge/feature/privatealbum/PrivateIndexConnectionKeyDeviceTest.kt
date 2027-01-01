package com.librestatic.lightforge.feature.privatealbum

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateIndexConnectionKeyDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "connection-key-${UUID.randomUUID()}.db"
    private val database = context.getDatabasePath(name)
    private val stored = PrivateIndexConnectionKey.file(context, name)

    @After fun clean() {
        context.deleteDatabase(name)
        context.noBackupFilesDir.listFiles()?.filter { it.name.startsWith(name) || it.path.startsWith(stored.path.removeSuffix(".fast")) }?.forEach(File::delete)
    }

    private fun openAlbum() {
        val db = PrivateAlbumDatabase.open(context, name)
        try { runBlocking { assertEquals(0, db.privateMediaDao().count()) } } finally { db.close() }
    }

    private fun tables(key: ByteArray) = SQLiteDatabase.openDatabase(
        database.path, key, null, SQLiteDatabase.OPEN_READONLY, PrivateIndexStorage.preserveOnCorruption, null,
    ).use { db -> db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToFirst(); it.getInt(0) } }

    @Test fun theIndexStillOpensWithThePasswordAlone() {
        openAlbum()
        val password = PrivateIndexKey(context, name).loadOrCreate(false)
        assertTrue(tables(password) > 0)
        assertEquals(tables(password), tables(PrivateIndexConnectionKey(context, name).derive(password)))
    }

    @Test fun anIndexCreatedWithThePasswordOpensWithTheDerivedKey() {
        System.loadLibrary("sqlcipher")
        requireNotNull(database.parentFile).mkdirs()
        val password = PrivateIndexKey(context, name).loadOrCreate(true)
        SQLiteDatabase.openDatabase(database.path, password, null, SQLiteDatabase.CREATE_IF_NECESSARY, PrivateIndexStorage.preserveOnCorruption, null)
            .use { it.execSQL("CREATE TABLE sample(id INTEGER)") }
        assertEquals(1, tables(PrivateIndexConnectionKey(context, name).derive(password)))
    }

    @Test fun aMissingDamagedOrForeignCopyIsComputedAgain() {
        openAlbum()
        val password = PrivateIndexKey(context, name).loadOrCreate(false)
        val expected = PrivateIndexConnectionKey(context, name).derive(password)
        val good = stored.readBytes()

        assertTrue(stored.delete())
        openAlbum()
        assertTrue(stored.exists())

        stored.writeBytes(good.also { it[20] = (it[20].toInt() xor 1).toByte() })
        openAlbum()
        assertArrayEquals(expected, PrivateIndexConnectionKey(context, name).derive(password))

        stored.writeBytes(byteArrayOf(1, 2, 3))
        openAlbum()

        PrivateIndexConnectionKey(context, name).derive(ByteArray(32) { 7 })
        openAlbum()
        assertArrayEquals(expected, PrivateIndexConnectionKey(context, name).derive(password))
    }

    @Test fun theStoredCopyDoesNotContainTheKeyAndGoesAwayWithTheIndex() {
        openAlbum()
        val password = PrivateIndexKey(context, name).loadOrCreate(false)
        val key = String(PrivateIndexConnectionKey(context, name).derive(password)).substring(2, 66)
        assertFalse(stored.readBytes().joinToString("") { "%02x".format(it) }.contains(key))
        PrivateIndexStorage(context, name).run { exclusively { deleteIndex() } }
        assertFalse(stored.exists())
    }
}
