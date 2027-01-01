package com.librestatic.lightforge.feature.privatealbum

import android.content.Context
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import com.librestatic.lightforge.core.security.PrivateKeyLoss
import java.io.File
import java.io.RandomAccessFile

/** What can be done with an album that did not open. */
enum class PrivateAlbumLoss {
    /** Nothing proves that it is lost: keep everything and let the person try again. */
    NotLost,

    /** It can never open again and holds no files, or a confirmed deletion was interrupted. */
    NothingToLose,

    /** It can never open again and its files are still stored: only the person may delete them. */
    NeedsConfirmation,

    /** The phone lost its key, but the recovery code still opens it. */
    Recoverable,
}

/**
 * Replaces an album whose key is gone for good with an empty one. The caller keeps the album closed.
 * The marker makes an interrupted deletion resume, and stops a new album from being created before
 * the old one is completely gone.
 */
internal class PrivateAlbumStartOver(
    private val context: Context,
    private val databaseName: String,
    private val isKeyLost: (String) -> Boolean = PrivateKeyLoss::isPermanentlyLost,
) {
    private val storage = PrivateIndexStorage(context, databaseName)
    private val key = PrivateIndexKey(context, databaseName)
    private val recovery = PrivateRecoveryRecord(context, databaseName)
    private val marker = markerFile(context, databaseName)
    private val containers = File(context.filesDir, "private-album")

    fun assess(): PrivateAlbumLoss = storage.exclusively {
        when {
            marker.exists() -> PrivateAlbumLoss.NothingToLose
            !isLost(masterAliases()) -> PrivateAlbumLoss.NotLost
            hasFiles() -> if (recovery.exists()) PrivateAlbumLoss.Recoverable else PrivateAlbumLoss.NeedsConfirmation
            else -> PrivateAlbumLoss.NothingToLose
        }
    }

    fun run(confirmed: Boolean) = storage.exclusively {
        var retired = emptyList<String>()
        if (!marker.exists()) {
            // Checked again here: the earlier answer may be old by the time the person confirms.
            val aliases = masterAliases()
            check(isLost(aliases)) { "The private album is not lost" }
            check(confirmed || !hasFiles()) { "Deleting private files needs confirmation" }
            retired = listOfNotNull(aliases?.master, aliases?.pending)
            check(marker.createNewFile())
            RandomAccessFile(marker, "rw").use { it.fd.sync() }
            PrivateIndexStorage.syncDirectory(requireNotNull(marker.parentFile))
        }
        if (containers.exists()) {
            requireNotNull(containers.listFiles()) { "Private files are unavailable" }.forEach(PrivatePortableJournal::deleteChecked)
            PrivateIndexStorage.syncDirectory(containers)
        }
        storage.deleteIndex()
        recovery.delete()
        // The main record goes last: an older backup of it must never be restored in its place.
        listOf(".new", ".bak", "").forEach { delete(File(key.file.path + it)) }
        PrivateIndexStorage.syncDirectory(requireNotNull(key.file.parentFile))
        (retired + key.alias).forEach { alias -> runCatching { PrivateAlbumCrypto.retireMasterKey(alias) } }
        delete(marker)
        PrivateIndexStorage.syncDirectory(requireNotNull(marker.parentFile))
    }

    /** Null when the index cannot name the keys it needs, for example when its record is damaged. */
    private fun masterAliases(): PrivateMasterAliases? = try {
        key.authenticatedAlias()?.let { PrivateMasterAliases(master = it) }
            ?: if (key.exists() && storage.isEncrypted() && isKeyLost(key.alias)) PrivateMasterAliases(master = key.alias)
            else storage.readMasterAliases()
    } catch (failure: Exception) {
        android.util.Log.w("PrivateAlbum", "The album keys could not be identified: ${failure.javaClass.simpleName}")
        null
    }

    private fun isLost(aliases: PrivateMasterAliases?): Boolean {
        val master = aliases?.master ?: return false
        // Until the previous key is retired, it can still open the files of an unfinished key change.
        return isKeyLost(master) && (aliases.previous == null || isKeyLost(aliases.previous))
    }

    private fun hasFiles(): Boolean = containers.exists() && containers.listFiles()?.isEmpty() != true

    private fun delete(file: File) {
        PrivateIndexStorage.requireRegularOrAbsent(file)
        check(!file.exists() || file.delete()) { "Private album cleanup requires retry" }
    }

    companion object {
        fun markerFile(context: Context, databaseName: String) = File(context.noBackupFilesDir, "$databaseName.starting-over")
    }
}

/** The key in use, the one it replaces while a key change is unfinished, and one not used yet. */
internal data class PrivateMasterAliases(val master: String?, val previous: String? = null, val pending: String? = null)
