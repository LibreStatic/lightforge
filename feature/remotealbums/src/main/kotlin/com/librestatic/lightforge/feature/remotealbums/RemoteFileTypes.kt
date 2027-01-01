package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaHeader
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** What one version of a file turned out to be. A null [mimeType] is neither a photo nor a video. */
data class RemoteFileType(
    val size: Long,
    val modifiedMillis: Long,
    val mimeType: String?,
    /** Of what is neither: its type of audio, empty when it is not audio either, null when nobody looked for it. */
    val sound: String? = null,
) {
    fun isOf(item: RemoteItem) = item.size == size && item.modifiedMillis == modifiedMillis
}

/** Finds out what files are from their first bytes and remembers it for each folder. Blocking. */
class RemoteFileTypes(
    private val directory: File,
    private val sessions: RemoteSessions,
    private val maxFolders: Int = 10_000,
) {
    @Synchronized
    fun saved(connectionId: String, path: RemotePath): Map<String, RemoteFileType> {
        val file = file(connectionId, path)
        if (!file.isFile) return emptyMap()
        val found = HashMap<String, RemoteFileType>()
        var read = 0
        val whole =
            try {
                file.inputStream().buffered().use { source ->
                    DataInputStream(GZIPInputStream(source).buffered()).let { input ->
                        while (true) {
                            // Each group was added on its own; the last one says how a file is now.
                            val version = input.read()
                            if (version < 0) break
                            if (version != Version && version != WithoutSound) throw IOException("Unknown version")
                            repeat(input.readInt()) {
                                val name = input.readUTF()
                                val size = input.readLong()
                                val modified = input.readLong()
                                val mimeType = input.readUTF().ifEmpty { null }
                                val sound = if (version != WithoutSound && input.readBoolean()) input.readUTF() else null
                                found[name] = RemoteFileType(size, modified, mimeType, sound)
                                read++
                            }
                        }
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        // Cut while it was being written, or full of files that changed since.
        if (!whole || read > found.size * 2) {
            runCatching {
                file.delete()
                if (found.isNotEmpty()) add(file, found)
            }
        }
        return found
    }

    /**
     * Looks at [items] one after another. A file that cannot be read keeps the type of its name. What was found
     * is remembered also when the connection ends halfway or [stop] says so.
     */
    fun find(
        connectionId: String,
        path: RemotePath,
        items: List<RemoteItem>,
        stop: () -> Boolean = { false },
        turn: RemoteTurn = RemoteTurn.Normal,
    ): Map<String, RemoteFileType> {
        val found = LinkedHashMap<String, RemoteFileType>()
        try {
            for (item in items) {
                if (stop()) break
                val head =
                    try {
                        sessions.use(connectionId, turn = turn, ownWork = true, task = RemoteTask(RemoteActivity.Details, path)) { browser ->
                            browser.open(path.child(item.name)).use { file ->
                                val buffer = ByteArray(minOf(MediaHeader.Bytes.toLong(), item.size).toInt())
                                var filled = 0
                                while (filled < buffer.size) {
                                    val read = file.read(filled.toLong(), buffer, filled, buffer.size - filled)
                                    if (read <= 0) break
                                    filled += read
                                }
                                buffer.copyOf(filled)
                            }
                        }
                    } catch (error: RemoteStorageException) {
                        if (error.failure in OnlyThisFile || error.answered) continue
                        throw error
                    }
                val mimeType = MediaHeader.mimeType(head, item.name)
                val sound = if (mimeType == null) MediaHeader.sound(head, item.name).orEmpty() else null
                found[item.name] = RemoteFileType(item.size, item.modifiedMillis, mimeType, sound)
            }
        } finally {
            // Without space to remember it, it is found again next time.
            if (found.isNotEmpty()) runCatching { remember(connectionId, path, found) }
        }
        return found
    }

    @Synchronized
    private fun remember(connectionId: String, path: RemotePath, found: Map<String, RemoteFileType>) {
        val file = file(connectionId, path)
        file.parentFile!!.mkdirs()
        add(file, found)
    }

    /** Adds to the end: writing everything again for each group would take forever in a folder with thousands of files. */
    private fun add(file: File, found: Map<String, RemoteFileType>) {
        DataOutputStream(GZIPOutputStream(FileOutputStream(file, true)).buffered()).use { output ->
            output.writeByte(Version)
            output.writeInt(found.size)
            found.forEach { (name, type) ->
                output.writeUTF(name)
                output.writeLong(type.size)
                output.writeLong(type.modifiedMillis)
                output.writeUTF(type.mimeType.orEmpty())
                output.writeBoolean(type.sound != null)
                type.sound?.let(output::writeUTF)
            }
        }
    }

    fun forgetConnection(connectionId: String) {
        File(directory, remoteKey(connectionId)).deleteRecursively()
    }

    fun trim() {
        val files = directory.walk().filter { it.isFile }.toList()
        if (files.size > maxFolders) {
            files.sortedBy { it.lastModified() }.take(files.size - maxFolders).forEach { it.delete() }
        }
    }

    private fun file(connectionId: String, path: RemotePath) =
        File(File(directory, remoteKey(connectionId)), remoteKey(connectionId, path.toString()))

    private companion object {
        const val Version = 3

        /** What was saved before audio was looked for. It is still good for photos and videos. */
        const val WithoutSound = 2
        val OnlyThisFile =
            setOf(RemoteFailure.PERMISSION, RemoteFailure.NOT_FOUND, RemoteFailure.INVALID_PATH, RemoteFailure.UNSUPPORTED)
    }
}
