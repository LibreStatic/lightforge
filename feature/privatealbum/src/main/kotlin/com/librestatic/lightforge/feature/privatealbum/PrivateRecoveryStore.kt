package com.librestatic.lightforge.feature.privatealbum

import android.content.Context
import android.util.AtomicFile
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import com.librestatic.lightforge.core.security.PrivateRecoveryCode
import java.io.File
import java.security.MessageDigest

/** The recovery code itself, wrapped with the album key so that it can be shown and used again. */
@Entity(tableName = "private_recovery")
data class PrivateRecoveryEntity(
    @PrimaryKey val id: Int = 0,
    val recoveryId: String,
    val wrappedSeed: ByteArray,
    val seedIv: ByteArray,
)

/** A second wrapper of the key of one item, which only the recovery code opens. */
@Entity(tableName = "private_recovery_wrappers")
data class PrivateRecoveryWrapperEntity(
    @PrimaryKey val mediaId: Long,
    val recoveryId: String,
    val wrappedKey: ByteArray,
    val iv: ByteArray,
)

@Dao
interface PrivateRecoveryDao {
    @Query("SELECT * FROM private_recovery WHERE id = 0")
    suspend fun get(): PrivateRecoveryEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: PrivateRecoveryEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putWrapper(entity: PrivateRecoveryWrapperEntity)
    @Query("SELECT * FROM private_recovery_wrappers WHERE mediaId = :mediaId AND recoveryId = :recoveryId")
    suspend fun wrapper(mediaId: Long, recoveryId: String): PrivateRecoveryWrapperEntity?
    @Query("SELECT * FROM private_media WHERE id NOT IN (SELECT mediaId FROM private_recovery_wrappers WHERE recoveryId = :recoveryId) ORDER BY id LIMIT :limit")
    suspend fun uncovered(recoveryId: String, limit: Int): List<PrivateMediaEntity>
    @Query("DELETE FROM private_recovery_wrappers WHERE mediaId = :mediaId")
    suspend fun deleteWrapper(mediaId: Long)
    @Query("DELETE FROM private_recovery_wrappers")
    suspend fun deleteWrappers()
    @Query("DELETE FROM private_recovery")
    suspend fun delete()
    @Query("SELECT * FROM private_media WHERE id > :after ORDER BY id LIMIT :limit")
    suspend fun mediaAfter(after: Long, limit: Int): List<PrivateMediaEntity>
    @Query("UPDATE private_media SET encryptedDataKey = :key, dataKeyIv = :iv WHERE id = :id")
    suspend fun replaceKey(id: Long, key: ByteArray, iv: ByteArray): Int
}

internal object PrivateRecoverySchema {
    fun create(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS private_recovery (id INTEGER NOT NULL PRIMARY KEY, recoveryId TEXT NOT NULL, wrappedSeed BLOB NOT NULL, seedIv BLOB NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS private_recovery_wrappers (mediaId INTEGER NOT NULL PRIMARY KEY, recoveryId TEXT NOT NULL, wrappedKey BLOB NOT NULL, iv BLOB NOT NULL)")
    }
}

/** A place that already has the recovery code. */
enum class PrivateRecoveryPlace { Manager, File }

/**
 * The index password wrapped with the recovery code. It lives outside the index because it has to be
 * readable while the index is closed. Without the code it reveals nothing.
 */
internal class PrivateRecoveryRecord(context: Context, private val databaseName: String) {
    private val identity = MessageDigest.getInstance("SHA-256").digest(databaseName.toByteArray())
        .joinToString("") { "%02x".format(it) }
    val file = File(context.noBackupFilesDir, "private-recovery-$identity.key")
    private val saved = File(context.noBackupFilesDir, "private-recovery-$identity.saved")

    fun exists() = file.exists() || File(file.path + ".bak").exists()

    /** Public: it names the code in a password manager and tells the codes of two albums apart. */
    fun recoveryId(): String = read().copyOfRange(HEADER.size, HEADER.size + ID_SIZE).toString(Charsets.US_ASCII)

    fun write(code: PrivateRecoveryCode, recoveryId: String, password: ByteArray) {
        require(password.size == 32 && recoveryId.length == ID_SIZE)
        val wrapped = code.wrap(password, context(recoveryId))
        val record = HEADER + recoveryId.toByteArray(Charsets.US_ASCII) + wrapped.iv + wrapped.encryptedKey
        check(record.size == SIZE)
        parts().forEach(PrivateIndexStorage::requireRegularOrAbsent)
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try { output.write(record); output.fd.sync(); atomic.finishWrite(output) }
        catch (failure: Throwable) { atomic.failWrite(output); throw failure }
        // Read back from disk and open it, so a code is never handed out that does not work.
        val opened = open(code)
        try { check(MessageDigest.isEqual(password, opened)) { "Private recovery record publication failed" } }
        finally { opened.fill(0) }
        PrivateIndexStorage.syncDirectory(requireNotNull(file.parentFile))
    }

    /** Fails when the code belongs to another album. */
    fun open(code: PrivateRecoveryCode): ByteArray {
        val record = read()
        val start = HEADER.size + ID_SIZE
        return code.unwrap(
            PrivateAlbumCrypto.EncryptedDataKey(record.copyOfRange(start + 12, SIZE), record.copyOfRange(start, start + 12)),
            context(recoveryId()),
        ).also { check(it.size == 32) }
    }

    fun delete() {
        (parts() + saved).forEach { part ->
            PrivateIndexStorage.requireRegularOrAbsent(part)
            check(!part.exists() || part.delete()) { "Private recovery cleanup requires retry" }
        }
    }

    /** Whether the person already keeps the current code somewhere. Holds nothing secret. */
    fun isSaved() = savedPlaces() != null

    /** Where the current code is kept; null when it is nowhere, empty when only an older version knew the place. */
    fun savedPlaces(): Set<PrivateRecoveryPlace>? {
        if (!exists() || !saved.isFile) return null
        val lines = saved.readText().lines()
        if (lines.first() != recoveryId()) return null
        return PrivateRecoveryPlace.entries.filter { it.name in lines.drop(1) }.toSet()
    }

    fun markSaved(recoveryId: String, place: PrivateRecoveryPlace): Boolean {
        if (!exists() || recoveryId() != recoveryId) return false
        saved.writeText((listOf(recoveryId) + (savedPlaces().orEmpty() + place).map { it.name }).joinToString("\n"))
        return true
    }

    /** The person can turn the reminder down even before a code exists. */
    fun needsReminder() = !saved.isFile
    fun dismissReminder() { if (!saved.isFile) saved.writeText("later") }

    private fun parts() = listOf(File(file.path + ".new"), File(file.path + ".bak"), file)

    private fun read(): ByteArray {
        parts().forEach(PrivateIndexStorage::requireRegularOrAbsent)
        val record = AtomicFile(file).openRead().use { input ->
            val bytes = ByteArray(SIZE + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count < 0) break
                size += count
            }
            bytes.copyOf(size)
        }
        require(record.size == SIZE && record.copyOf(HEADER.size).contentEquals(HEADER)) { "Invalid private recovery record" }
        return record
    }

    private fun context(recoveryId: String) = "Lightforge private index recovery v1:$databaseName:$recoveryId"

    companion object {
        private val HEADER = byteArrayOf(85, 71, 82, 75, 1)
        private const val ID_SIZE = 8
        private const val SIZE = 5 + ID_SIZE + 12 + 48
        fun newId(): String = java.util.UUID.randomUUID().toString().take(ID_SIZE).uppercase(java.util.Locale.ROOT)
    }
}
