package com.librestatic.lightforge.feature.privatealbum

import android.content.Context
import android.content.pm.PackageManager
import androidx.room.withTransaction
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import com.librestatic.lightforge.core.security.PrivateRecoveryCode
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The code is well written, but it belongs to another album. */
class PrivateRecoveryCodeMismatchException : IllegalArgumentException("The recovery code belongs to another album")

/**
 * One attempt to open a lost album. It keeps its progress in memory: the authorization of the new key
 * lasts 30 seconds, and a large album may need the person to confirm more than once.
 */
internal class PrivateRecoveryAttempt(val code: PrivateRecoveryCode) {
    var targetAlias: String? = null
    val rewrapped = mutableMapOf<Long, PrivateAlbumCrypto.EncryptedDataKey>()
}

/** Holds the opened code while a batch of items is added, so each item does not ask the Keystore for it again. */
internal class PrivateRecoveryCodeCache {
    private var opened: Pair<String, PrivateRecoveryCode>? = null
    @Synchronized fun get(recoveryId: String, open: () -> PrivateRecoveryCode): PrivateRecoveryCode =
        opened?.takeIf { it.first == recoveryId }?.second ?: open().also { opened = recoveryId to it }
}

/** Wraps the keys of new items for the recovery code, together with the row that stores each item. */
internal class PrivateRecoveryWrapping(private val recoveryId: String, private val wrapped: PrivateAlbumCrypto.EncryptedDataKey) {
    val id get() = recoveryId
    fun entity(mediaId: Long) = PrivateRecoveryWrapperEntity(mediaId, recoveryId, wrapped.encryptedKey, wrapped.iv)
}

/**
 * Keeps a second way into the album that does not depend on the screen lock. Once it is on, an item is
 * only stored together with its recovery wrapper, so the code always opens the whole album.
 */
internal class PrivateAlbumRecovery(private val context: Context, private val databaseName: String) {
    private val record = PrivateRecoveryRecord(context, databaseName)

    /** Creates the code the first time and returns the same one later. Safe to repeat after a failure. */
    suspend fun prepareCode(database: PrivateAlbumDatabase): PrivateRecoveryCode {
        val dao = database.recoveryDao()
        val alias = requireNotNull(database.metadataDao().get()?.takeIf { it.isSetup }?.keyAlias)
        val indexKey = PrivateIndexKey(context, databaseName)
        // An older album first moves to its final key; the code would not follow that change.
        check(database.keyProtectionDao().job() == null && indexKey.isProtected(alias)) { "The private album is not protected yet" }
        val master = PrivateAlbumCrypto.requireExistingMasterKey(alias)
        val stored = dao.get() ?: run {
            val wrapped = PrivateAlbumCrypto.encryptDataKey(PrivateRecoveryCode.generate().toSecretKey(), master)
            PrivateRecoveryEntity(recoveryId = PrivateRecoveryRecord.newId(), wrappedSeed = wrapped.encryptedKey, seedIv = wrapped.iv)
                .also { dao.put(it) }
        }
        val code = open(stored, master)
        while (true) {
            currentCoroutineContext().ensureActive()
            val pending = dao.uncovered(stored.recoveryId, 32)
            if (pending.isEmpty()) break
            for (row in pending) {
                val key = PrivateAlbumCrypto.decryptDataKey(PrivateAlbumCrypto.EncryptedDataKey(row.encryptedDataKey, row.dataKeyIv), master)
                dao.putWrapper(wrapping(code, stored.recoveryId, key, row.containerPath).entity(row.id))
            }
        }
        if (!isRecorded(code, stored.recoveryId)) {
            val password = indexKey.loadOrCreate(allowCreation = false)
            try { record.write(code, stored.recoveryId, password) } finally { password.fill(0) }
        }
        return code
    }

    /** The index password never changes while the album exists, so a record that this code opens is still good. */
    private fun isRecorded(code: PrivateRecoveryCode, recoveryId: String): Boolean = try {
        record.exists() && record.recoveryId() == recoveryId && record.open(code).let { it.fill(0); true }
    } catch (_: Exception) { false }

    /**
     * Opens the lost album with the code and moves it to a new key bound to the current screen lock.
     * The media files are not touched. Until the last step the old state stays valid for a new attempt.
     */
    suspend fun restore(attempt: PrivateRecoveryAttempt) {
        val password = try { record.open(attempt.code) }
        catch (_: GeneralSecurityException) { throw PrivateRecoveryCodeMismatchException() }
        try {
            val database = PrivateAlbumDatabase.open(context, databaseName, password)
            try { restore(attempt, database, password) } finally { database.close() }
        } finally { password.fill(0) }
    }

    private suspend fun restore(attempt: PrivateRecoveryAttempt, database: PrivateAlbumDatabase, password: ByteArray) {
        val dao = database.recoveryDao()
        val metadata = requireNotNull(database.metadataDao().get())
        val recoveryId = record.recoveryId()
        check(dao.get()?.recoveryId == recoveryId) { "The private recovery record is not the current one" }
        val target = attempt.targetAlias ?: (PrivateAlbumCrypto.AUTHENTICATED_MASTER_PREFIX + UUID.randomUUID()).also {
            PrivateAlbumCrypto.createAuthenticatedMasterKey(it, context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE))
            attempt.targetAlias = it
        }
        val master = PrivateAlbumCrypto.requireExistingMasterKey(target)
        val seed = PrivateAlbumCrypto.encryptDataKey(attempt.code.toSecretKey(), master)
        var last = 0L
        while (true) {
            val rows = dao.mediaAfter(last, 64)
            if (rows.isEmpty()) break
            for (row in rows) {
                currentCoroutineContext().ensureActive()
                last = row.id
                if (row.id in attempt.rewrapped) continue
                val wrapper = checkNotNull(dao.wrapper(row.id, recoveryId)) { "A private item has no recovery key" }
                val bytes = attempt.code.unwrap(PrivateAlbumCrypto.EncryptedDataKey(wrapper.wrappedKey, wrapper.iv), itemContext(recoveryId, row.containerPath))
                try {
                    val wrapped = PrivateAlbumCrypto.encryptDataKey(SecretKeySpec(bytes, "AES"), master)
                    val verified = PrivateAlbumCrypto.decryptDataKey(wrapped, master).encoded
                    try { check(MessageDigest.isEqual(bytes, verified)) { "Private rewrap verification failed" } } finally { verified.fill(0) }
                    attempt.rewrapped[row.id] = wrapped
                } finally { bytes.fill(0) }
            }
        }
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            PrivateMasterKeyProtection(context, database).requireFullDurability()
            database.withTransaction {
                check(database.privateMediaDao().count() == attempt.rewrapped.size) { "The private album changed during recovery" }
                attempt.rewrapped.forEach { (id, key) -> check(dao.replaceKey(id, key.encryptedKey, key.iv) == 1) }
                dao.put(PrivateRecoveryEntity(recoveryId = recoveryId, wrappedSeed = seed.encryptedKey, seedIv = seed.iv))
                database.keyProtectionDao().clearStaging()
                database.keyProtectionDao().job()?.let { database.keyProtectionDao().deleteJob(it.migrationId) }
                database.metadataDao().upsert(metadata.copy(keyAlias = target))
            }
            // The index still names the lost key until this file is replaced, so an interruption here
            // only means that the code is asked for once more.
            val index = PrivateIndexKey(context, databaseName)
            val previous = index.authenticatedAlias()
            index.replaceLost(target, password)
            // The new key now belongs to the album: abandoning the attempt must not delete it.
            attempt.targetAlias = null
            listOfNotNull(previous, metadata.keyAlias).distinct().filter { it != target }
                .forEach { alias -> runCatching { PrivateAlbumCrypto.retireMasterKey(alias) } }
        }
    }

    companion object {
        /** Null while the album has no recovery code. */
        suspend fun wrapper(database: PrivateAlbumDatabase, master: SecretKey, cache: PrivateRecoveryCodeCache? = null): ((dataKey: SecretKey, containerPath: String) -> PrivateRecoveryWrapping)? {
            val stored = database.recoveryDao().get() ?: return null
            val code = cache?.get(stored.recoveryId) { open(stored, master) } ?: open(stored, master)
            return { dataKey, containerPath -> wrapping(code, stored.recoveryId, dataKey, containerPath) }
        }

        /** Inside the transaction that stores the item. A code created meanwhile fails the import, never the coverage. */
        suspend fun store(database: PrivateAlbumDatabase, mediaId: Long, wrapping: PrivateRecoveryWrapping?) {
            check(database.recoveryDao().get()?.recoveryId == wrapping?.id) { "The recovery code changed during import" }
            wrapping?.let { database.recoveryDao().putWrapper(it.entity(mediaId)) }
        }

        private fun open(stored: PrivateRecoveryEntity, master: SecretKey) = PrivateRecoveryCode.fromSecretKey(
            PrivateAlbumCrypto.decryptDataKey(PrivateAlbumCrypto.EncryptedDataKey(stored.wrappedSeed, stored.seedIv), master),
        )

        private fun wrapping(code: PrivateRecoveryCode, recoveryId: String, dataKey: SecretKey, containerPath: String): PrivateRecoveryWrapping {
            val bytes = requireNotNull(dataKey.encoded)
            return try { PrivateRecoveryWrapping(recoveryId, code.wrap(bytes, itemContext(recoveryId, containerPath))) } finally { bytes.fill(0) }
        }

        /** The file name binds each wrapper to its own item; the folder may differ after an app data move. */
        private fun itemContext(recoveryId: String, containerPath: String) =
            "Lightforge private item recovery v1:$recoveryId:${java.io.File(containerPath).name}"
    }
}
