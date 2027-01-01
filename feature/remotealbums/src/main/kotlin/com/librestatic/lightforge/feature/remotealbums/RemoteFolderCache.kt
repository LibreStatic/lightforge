package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemoteFingerprint
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** The last known contents of each opened folder, so it appears at once and also without a connection. */
class RemoteFolderCache(private val directory: File, private val maxFolders: Int = 10_000) {
    class Saved(
        val listing: RemoteListing,
        /** When the server last said that this is what there is. */
        val readAtMillis: Long,
        /** When all of it was last compared, and not only the time of the folder. */
        val fullAtMillis: Long = readAtMillis,
        /** What the server said about the folder itself just before it was read; null when it does not say. */
        val folderTime: Long? = null,
        /** The one that this phone took of the rows. The one of the server is in [listing]. */
        val fingerprint: RemoteFingerprint? = null,
    )

    fun read(connectionId: String, path: RemotePath): Saved? {
        val file = file(connectionId, path)
        if (!file.isFile) return null
        return try {
            file.inputStream().buffered().use { plain ->
                val head = DataInputStream(plain)
                if (head.readInt() != Version) return null
                val readAt = head.readLong()
                val fullAt = head.readLong()
                val folderTime = head.readLong().takeIf { it != NoTime }
                DataInputStream(GZIPInputStream(plain).buffered()).use { input ->
                    val truncated = input.readBoolean()
                    val order =
                        input.readByte().toInt().takeIf { it >= 0 }?.let { RemoteOrder(RemoteOrder.By.entries[it / 2], reversed = it % 2 == 1) }
                    val server = input.fingerprint()
                    val own = input.fingerprint()
                    val count = input.readInt()
                    val rows = RemoteRows.Builder(count)
                    repeat(count) {
                        val name = input.readUTF()
                        val marks = input.readByte().toInt()
                        rows.add(
                            name, marks and 1 != 0, input.readLong(), input.readLong(), link = marks and 2 != 0,
                            target = if (marks and 8 != 0) input.readUTF() else null, hidden = marks and 4 != 0,
                        )
                    }
                    Saved(RemoteListing(rows.rows(), truncated, order, server), readAt, fullAt, folderTime, own)
                }
            }
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    /** When a folder was read and the date it had, without reading what is in it. Null when it is not here. */
    class Times(val readAtMillis: Long, val folderTime: Long?)

    fun times(connectionId: String, path: RemotePath): Times? =
        try {
            DataInputStream(file(connectionId, path).inputStream().buffered(64)).use { head ->
                if (head.readInt() != Version) return null
                val readAt = head.readLong()
                head.readLong()
                Times(readAt, head.readLong().takeIf { it != NoTime })
            }
        } catch (_: IOException) {
            null
        }

    fun write(connectionId: String, path: RemotePath, listing: RemoteListing, readAtMillis: Long) =
        write(connectionId, path, Saved(listing, readAtMillis))

    fun write(connectionId: String, path: RemotePath, saved: Saved) {
        val file = file(connectionId, path)
        val folder = file.parentFile!!
        folder.mkdirs()
        val next = File.createTempFile("folder", ".new", folder)
        val rows = RemoteRows.of(saved.listing.items)
        try {
            next.outputStream().use { plain ->
                DataOutputStream(plain).apply {
                    writeInt(Version)
                    writeTimes(saved.readAtMillis, saved.fullAtMillis, saved.folderTime)
                }
                DataOutputStream(GZIPOutputStream(plain).buffered()).use { output ->
                    output.writeBoolean(saved.listing.truncated)
                    output.writeByte(saved.listing.order?.let { it.by.ordinal * 2 + if (it.reversed) 1 else 0 } ?: -1)
                    output.fingerprint(saved.listing.fingerprint)
                    output.fingerprint(saved.fingerprint)
                    output.writeInt(rows.size)
                    for (row in rows.indices) {
                        val target = rows.target(row)
                        output.writeUTF(rows.name(row))
                        output.writeByte(
                            (if (rows.isFolder(row)) 1 else 0) + (if (rows.isLink(row)) 2 else 0) + (if (rows.isHidden(row)) 4 else 0) +
                                if (target != null) 8 else 0,
                        )
                        output.writeLong(rows.bytes(row))
                        output.writeLong(rows.modified(row))
                        if (target != null) output.writeUTF(target)
                    }
                }
            }
            if (!next.renameTo(file)) throw IOException("Could not save the folder")
        } finally {
            next.delete()
        }
    }

    /** The server said that nothing changed: only the times are written, and not what may be megabytes. */
    fun seenAgain(connectionId: String, path: RemotePath, readAtMillis: Long, fullAtMillis: Long, folderTime: Long?) {
        val file = file(connectionId, path)
        if (!file.isFile) return
        val times = ByteArrayOutputStream(24).also { DataOutputStream(it).writeTimes(readAtMillis, fullAtMillis, folderTime) }
        RandomAccessFile(file, "rw").use {
            it.seek(4)
            it.write(times.toByteArray())
        }
    }

    private fun DataOutputStream.writeTimes(readAt: Long, fullAt: Long, folderTime: Long?) {
        writeLong(readAt)
        writeLong(fullAt)
        writeLong(folderTime ?: NoTime)
        flush()
    }

    private fun DataInputStream.fingerprint(): RemoteFingerprint? {
        val kind = readUTF()
        val value = readUTF()
        return if (kind.isEmpty()) null else RemoteFingerprint(kind, value)
    }

    private fun DataOutputStream.fingerprint(value: RemoteFingerprint?) {
        writeUTF(value?.kind.orEmpty())
        writeUTF(value?.value.orEmpty())
    }

    /** Whether the dates of the folders of this server move when something comes or goes. True until it is seen not to. */
    fun trustsDates(connectionId: String): Boolean = !undated(connectionId).exists()

    fun distrustDates(connectionId: String) {
        val file = undated(connectionId)
        file.parentFile!!.mkdirs()
        file.createNewFile()
    }

    private fun undated(connectionId: String) = File(connectionDirectory(connectionId), Undated)

    fun forget(connectionId: String, path: RemotePath) {
        file(connectionId, path).delete()
    }

    fun forgetConnection(connectionId: String) {
        connectionDirectory(connectionId).deleteRecursively()
    }

    /** Drops the folders that were opened longest ago. */
    fun trim() {
        val files = directory.walk().filter { it.isFile && it.name != Undated }.toList()
        if (files.size > maxFolders) {
            files.sortedBy { it.lastModified() }.take(files.size - maxFolders).forEach { it.delete() }
        }
    }

    private fun connectionDirectory(connectionId: String) = File(directory, remoteKey(connectionId))

    private fun file(connectionId: String, path: RemotePath) =
        File(connectionDirectory(connectionId), remoteKey(connectionId, path.toString()))

    private companion object {
        /** Up to 2 a link was saved as what it leads to, which can be out of the album. Up to 3 nothing said what is hidden. Up to 4 nothing said how to know if it changed. */
        const val Version = 5
        const val NoTime = Long.MIN_VALUE
        const val Undated = "undated"
    }
}
