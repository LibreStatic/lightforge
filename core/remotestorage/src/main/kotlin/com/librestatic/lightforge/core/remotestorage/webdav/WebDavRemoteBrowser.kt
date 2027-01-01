package com.librestatic.lightforge.core.remotestorage.webdav

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.io.OutputStream

internal class WebDavRemoteBrowser(private val client: WebDavClient) : RemoteBrowser {
    override val concurrent = true
    override val manyConnections = true
    override val connected: Boolean
        get() = !client.closed

    override fun list(folder: RemotePath, limit: Int): RemoteListing = client.list(folder, limit)

    override fun read(folder: RemotePath, order: RemoteOrder?, limit: Int, onPart: ((RemoteRows) -> Unit)?): RemoteListing =
        client.list(folder, limit, onPart)

    override fun folderTime(folder: RemotePath): Long? = client.folderTime(folder)

    override fun stat(path: RemotePath): RemoteItem? = client.stat(path)

    override fun open(path: RemotePath): RemoteReadable {
        val size = client.stat(path)?.takeUnless { it.directory }?.size
            ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        return object : RemoteReadable {
            override val size = size

            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= size) return -1
                val wanted = minOf(length.toLong(), size - position).toInt()
                client.read(path, position, wanted.toLong()).use { input ->
                    var done = 0
                    while (done < wanted) {
                        val count = input.read(buffer, offset + done, wanted - done)
                        if (count < 0) break
                        done += count
                    }
                    return if (done == 0) -1 else done
                }
            }

            override fun close() = Unit
        }
    }

    override fun create(path: RemotePath): OutputStream {
        requireFree(path)
        return client.create(path)
    }

    override fun createFolder(path: RemotePath) {
        requireFree(path)
        client.createFolder(path)
    }

    /** Asked first because not every server honours "do not overwrite". */
    private fun requireFree(path: RemotePath) {
        if (client.stat(path) != null) throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
    }

    override fun move(from: RemotePath, to: RemotePath) {
        requireFree(to)
        val directory = client.stat(from)?.directory ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        client.move(from, to, directory)
    }

    override fun delete(path: RemotePath, directory: Boolean) {
        // WebDAV deletes a folder with everything in it, which this call must never do.
        if (directory && client.list(path, 1).items.isNotEmpty()) throw RemoteStorageException(RemoteFailure.CONFLICT)
        client.delete(path, directory)
    }

    override fun close() = client.close()
}
