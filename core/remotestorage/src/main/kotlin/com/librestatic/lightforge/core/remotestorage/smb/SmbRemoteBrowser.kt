package com.librestatic.lightforge.core.remotestorage.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream

/** Opens everything shared for reading, writing and deleting: looking at a folder never locks it for others. */
internal class SmbRemoteBrowser(
    private val client: SMBClient,
    private val sockets: Closeable,
    private val share: DiskShare,
    private val cancellation: RemoteCancellation,
) : RemoteBrowser {
    override val concurrent = true
    override val connected: Boolean
        get() = share.isConnected

    private inline fun <T> operation(block: () -> T): T =
        try {
            cancellation.check()
            block()
        } catch (error: Exception) {
            throw mapped(error, cancellation)
        }

    private fun path(value: RemotePath): String {
        // ":" would open another stream of the file and "\\" another folder.
        require(value.segments.none { ':' in it || '\\' in it })
        return value.segments.joinToString("\\")
    }

    override fun list(folder: RemotePath, limit: Int): RemoteListing = read(folder, null, limit, null)

    override fun read(folder: RemotePath, order: RemoteOrder?, limit: Int, onPart: ((RemoteRows) -> Unit)?): RemoteListing = operation {
        val items = RemoteRows.Builder()
        var truncated = false
        share.openDirectory(
            path(folder),
            setOf(AccessMask.FILE_LIST_DIRECTORY, AccessMask.FILE_READ_ATTRIBUTES),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            setOf(SMB2CreateOptions.FILE_DIRECTORY_FILE),
        ).use { directory ->
            val iterator = directory.iterator()
            while (iterator.hasNext()) {
                cancellation.check()
                val entry = iterator.next()
                if (!RemotePath.isSafeName(entry.fileName)) continue
                val attributes = entry.fileAttributes
                if (attributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) continue
                if (items.size == limit) {
                    truncated = true
                    break
                }
                items.add(
                    entry.fileName,
                    attributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L,
                    entry.endOfFile,
                    entry.lastWriteTime.toEpochMillis(),
                    hidden = attributes and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L,
                )
                if (RemoteBrowser.isPart(items.size)) onPart?.invoke(items.rows())
            }
        }
        RemoteListing(items.rows(), truncated)
    }

    override fun folderTime(folder: RemotePath): Long? = operation {
        share.getFileInformation(path(folder)).basicInformation.lastWriteTime.toEpochMillis().takeIf { it > 0 }
    }

    override fun stat(path: RemotePath): RemoteItem? = operation {
        try {
            val info = share.getFileInformation(path(path))
            RemoteItem(
                path.name,
                info.standardInformation.isDirectory,
                info.standardInformation.endOfFile,
                info.basicInformation.lastWriteTime.toEpochMillis(),
                hidden = info.basicInformation.fileAttributes and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L,
            )
        } catch (error: SMBApiException) {
            if (error.statusCode == 0xC0000034L || error.statusCode == 0xC000003AL) null else throw error
        }
    }

    private fun openFile(path: RemotePath, access: Set<AccessMask>, create: Boolean = false): SmbFile =
        share.openFile(
            path(path),
            access,
            setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            if (create) SMB2CreateDisposition.FILE_CREATE else SMB2CreateDisposition.FILE_OPEN,
            setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        )

    override fun open(path: RemotePath): RemoteReadable = operation {
        val handle = openFile(path, setOf(AccessMask.FILE_READ_DATA, AccessMask.FILE_READ_ATTRIBUTES))
        val size = try {
            handle.fileInformation.standardInformation.endOfFile
        } catch (error: Exception) {
            runCatching { handle.close() }
            throw error
        }
        object : RemoteReadable {
            override val size = size

            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = operation {
                if (position >= size) return@operation -1
                val wanted = minOf(length.toLong(), size - position).toInt()
                var done = 0
                while (done < wanted) {
                    cancellation.check()
                    val count = handle.read(buffer, position + done, offset + done, wanted - done)
                    if (count <= 0) break
                    done += count
                }
                if (done == 0) -1 else done
            }

            override fun close() {
                runCatching { handle.close() }
            }
        }
    }

    override fun create(path: RemotePath): OutputStream = operation {
        val handle = openFile(path, setOf(AccessMask.FILE_WRITE_DATA, AccessMask.FILE_READ_ATTRIBUTES), create = true)
        object : OutputStream() {
            private var position = 0L
            private var ended = false

            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

            override fun write(bytes: ByteArray, start: Int, length: Int) = operation {
                var written = 0
                while (written < length) {
                    cancellation.check()
                    val count = handle.write(bytes, position, start + written, minOf(length - written, 256 * 1024)).toInt()
                    if (count <= 0) throw IOException("Write made no progress")
                    position += count
                    written += count
                }
            }

            override fun close() {
                if (ended) return
                ended = true
                try {
                    operation { handle.flush() }
                } finally {
                    runCatching { handle.close() }
                }
            }
        }
    }

    override fun createFolder(path: RemotePath) = operation {
        share.openDirectory(
            path(path),
            setOf(AccessMask.FILE_LIST_DIRECTORY),
            setOf(FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_CREATE,
            setOf(SMB2CreateOptions.FILE_DIRECTORY_FILE),
        ).close()
    }

    override fun move(from: RemotePath, to: RemotePath) = operation {
        share.open(
            path(from),
            setOf(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        ).use { it.rename(path(to), false) }
    }

    override fun delete(path: RemotePath, directory: Boolean) = operation {
        // Not recursive: a folder that is not empty is refused by the server.
        if (directory) share.rmdir(path(path), false) else share.rm(path(path))
    }

    override fun setModified(path: RemotePath, millis: Long) = operation {
        openFile(path, setOf(AccessMask.FILE_WRITE_ATTRIBUTES)).use {
            val time = FileTime.ofEpochMillis(millis)
            it.setFileInformation(
                FileBasicInformation(
                    FileBasicInformation.DONT_SET, FileBasicInformation.DONT_SET, time, FileBasicInformation.DONT_SET, 0,
                ),
            )
        }
    }

    override fun close() {
        sockets.close()
        runCatching { client.close() }
    }
}
