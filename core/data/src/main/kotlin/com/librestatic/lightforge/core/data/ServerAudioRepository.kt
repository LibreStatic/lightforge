package com.librestatic.lightforge.core.data

import androidx.room.withTransaction
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.audioServer
import com.librestatic.lightforge.core.database.serverAudioVolume
import com.librestatic.lightforge.core.database.serverRelativePath
import com.librestatic.lightforge.core.mediastore.audioKindByPlace
import java.nio.ByteBuffer
import java.security.MessageDigest

/** One audio file in a folder of a server, as its listing says. */
data class ServerSound(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    /** Where it goes among the others by date. */
    val fileDateMillis: Long = modifiedMillis,
)

/**
 * The audio of the server collections that Photos shows, next to the audio of the device. Each server is a volume of
 * its own, which reading the audio of the device never touches. Nothing here reaches a server, and nothing the person
 * decided is in these rows, so what stops being listed is deleted.
 *
 * [AudioItemEntity.generationModified] is the exact date of the file: with it and the size, the file can be asked for.
 */
class ServerAudioRepository(private val database: GalleryDatabase) {
    private val dao = database.audioDao()

    /** What a folder holds now; with [whole] false there is more in it. A folder that did not change writes nothing. */
    suspend fun saveFolder(connectionId: String, folder: String, sounds: List<ServerSound>, whole: Boolean) {
        val volume = serverAudioVolume(connectionId)
        val known = dao.inFolder(volume, serverRelativePath(folder)).associateByTo(HashMap()) { it.mediaStoreId }
        val changed = sounds.distinctBy { it.name }.mapNotNull { sound ->
            val row = sound.row(volume, folder)
            val before = known.remove(row.mediaStoreId)
            // The length is learned from the contents, which are the same ones while the size and the date are.
            val sameFile = before != null && before.sizeBytes == row.sizeBytes && before.generationModified == row.generationModified
            val now = if (sameFile) row.copy(durationMillis = before!!.durationMillis) else row
            now.takeIf { it != before }
        }
        for (part in changed.chunked(Part)) dao.upsertItems(part)
        if (whole) known.keys.chunked(Part).forEach { dao.deleteIds(volume, it) }
    }

    /** After every folder of a collection was gone through; see [ServerItemsRepository.finish]. */
    suspend fun finish(connectionId: String, root: String, seen: Set<String>, unread: Set<String>) =
        keepFolders(connectionId) { folder -> !folder.isIn(root) || folder in seen || unread.any { folder.isIn(it) } }

    /** Takes out at once what is of none of the [servers] of the app, null when they are not known, or is not [shown]. */
    suspend fun show(servers: Set<String>?, shown: (connectionId: String, folder: String) -> Boolean) {
        for (volume in dao.serverVolumes()) {
            val connectionId = audioServer(volume) ?: continue
            if (servers != null && connectionId !in servers) dao.deleteVolume(volume) else keepFolders(connectionId) { shown(connectionId, it) }
        }
    }

    suspend fun learnDuration(connectionId: String, path: String, durationMillis: Long) {
        if (durationMillis > 0) dao.setDuration(serverAudioVolume(connectionId), serverSoundId(path), durationMillis)
    }

    /** After the app deleted a file or a folder on the server. */
    suspend fun deleted(connectionId: String, path: String) {
        dao.deleteIds(serverAudioVolume(connectionId), listOf(serverSoundId(path)))
        keepFolders(connectionId) { !it.isIn(path) }
    }

    /** After the app renamed or moved a file or a folder on the server. */
    suspend fun moved(connectionId: String, from: String, to: String) {
        if (from == to) return
        val volume = serverAudioVolume(connectionId)
        database.withTransaction {
            dao.item(volume, serverSoundId(from))?.let { place(it, to.substringBeforeLast('/').ifEmpty { "/" }, to.substringAfterLast('/')) }
            for (relativePath in dao.folders(volume)) {
                val folder = serverFolder(relativePath)
                if (!folder.isIn(from)) continue
                val target = to + folder.removePrefix(from)
                dao.inFolder(volume, relativePath).forEach { place(it, target, it.displayName.orEmpty()) }
            }
        }
    }

    private suspend fun place(item: AudioItemEntity, folder: String, name: String) {
        dao.deleteIds(item.volumeName, listOf(item.mediaStoreId))
        val sound = ServerSound(name, item.mimeType.orEmpty(), item.sizeBytes, item.generationModified, item.timelineSortMillis)
        dao.upsertItems(listOf(sound.row(item.volumeName, folder).copy(durationMillis = item.durationMillis)))
    }

    private suspend fun keepFolders(connectionId: String, kept: (folder: String) -> Boolean) {
        val volume = serverAudioVolume(connectionId)
        for (relativePath in dao.folders(volume)) {
            if (!kept(serverFolder(relativePath))) dao.deleteFolder(volume, relativePath)
        }
    }

    private fun ServerSound.row(volume: String, folder: String): AudioItemEntity {
        val relativePath = serverRelativePath(folder)
        val seconds = maxOf(modifiedMillis, 0) / 1000
        return AudioItemEntity(
            volumeName = volume,
            mediaStoreId = serverSoundId("${folder.trimEnd('/')}/$name"),
            kind = audioKindByPlace(relativePath, name).key,
            mimeType = mimeType,
            displayName = name,
            title = null,
            artist = null,
            album = null,
            albumId = null,
            trackNumber = null,
            sizeBytes = sizeBytes,
            durationMillis = 0,
            dateTakenMillis = null,
            dateAddedSeconds = seconds,
            dateModifiedSeconds = seconds,
            timelineSortMillis = fileDateMillis,
            generationAdded = 0,
            generationModified = modifiedMillis,
            bucketId = null,
            bucketDisplayName = relativePath.trimEnd('/').substringAfterLast('/').ifEmpty { null },
            relativePath = relativePath,
            isFavorite = false,
            isTrashed = false,
            dateExpiresSeconds = null,
            isAccessible = true,
            lastSeenScanId = 0,
        )
    }

    private companion object {
        const val Part = 400
    }
}

/** The folder on the server of an [AudioItemEntity.relativePath]. */
fun serverFolder(relativePath: String?): String = "/" + relativePath.orEmpty().trim('/')

/** The same number for the same place of a server, always positive. */
internal fun serverSoundId(path: String): Long =
    ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(path.toByteArray())).long and Long.MAX_VALUE

private fun String.isIn(folder: String): Boolean = folder == "/" || this == folder || startsWith("$folder/")
