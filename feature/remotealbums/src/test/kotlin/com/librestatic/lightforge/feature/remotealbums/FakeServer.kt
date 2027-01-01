package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicInteger

/** A server in memory. Files are byte arrays and folders are null. */
class FakeServer(private val concurrent: Boolean = true) {
    val entries: MutableMap<String, ByteArray?> = java.util.Collections.synchronizedMap(TreeMap())
    val dates = mutableMapOf<String, Long>()
    val connections = AtomicInteger()
    val lists = java.util.concurrent.CopyOnWriteArrayList<String>()
    val open = AtomicInteger()
    @Volatile var failConnect: RemoteFailure? = null
    val forbidden = mutableSetOf<String>()
    /** Folders that lead to another one, as links do. */
    val links = mutableMapOf<String, String>()
    /** Whether the server says what is a link; some, like a NAS over SMB, show them as any other folder. */
    var tellsLinks = false
    /** Whether the server says when a folder changed. */
    var folderTimes = false
    /** Folders and files the server marks as hidden. */
    val hidden = mutableSetOf<String>()
    /** What a link says, when it is not the whole address of [links]. */
    val says = mutableMapOf<String, String?>()
    /** Every path asked for, whatever for. */
    val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** Called before every request; may throw. */
    @Volatile var before: (String) -> Unit = {}
    /** Bytes of files, and what is called after each piece of one. */
    val sent = java.util.concurrent.atomic.AtomicLong()
    @Volatile var onSent: (String, Long) -> Unit = { _, _ -> }
    /** Drops every connection made until now. */
    @Volatile var generation = 0

    fun file(path: String, bytes: ByteArray = path.toByteArray(), date: Long = 0) {
        var folder = RemotePath.parse(path).parent
        while (folder != null && folder.segments.isNotEmpty()) {
            entries.putIfAbsent(folder.toString(), null)
            folder = folder.parent
        }
        entries[path] = bytes
        dates[path] = date
    }

    fun connect(): RemoteBrowser {
        failConnect?.let { throw RemoteStorageException(it) }
        connections.incrementAndGet()
        open.incrementAndGet()
        return Browser(generation)
    }

    private inner class Browser(private val born: Int) : RemoteBrowser {
        override val concurrent = this@FakeServer.concurrent
        private var closed = false
        override val connected
            get() = !closed && born == generation

        private fun check() {
            if (!connected) throw RemoteStorageException(RemoteFailure.CONNECTION)
        }

        override fun list(folder: RemotePath, limit: Int): RemoteListing {
            check()
            asked += folder.toString()
            before(folder.toString())
            lists += folder.toString()
            if (folder.toString() in forbidden) fail(RemoteFailure.PERMISSION)
            val real = real(folder)
            if (real.segments.isNotEmpty() && !entries.containsKey(real.toString())) fail(RemoteFailure.NOT_FOUND)
            val items = entries.keys.toList().map(RemotePath::parse).filter { it.parent == real }.map(::item)
            return RemoteListing(items.take(limit), items.size > limit)
        }

        private fun item(path: RemotePath): RemoteItem {
            val at = path.toString()
            val bytes = entries[at]
            val date = dates[at] ?: 0
            if (tellsLinks && at in links) return RemoteItem(path.name, false, 0, date, link = true, target = says.getOrDefault(at, links[at]))
            return RemoteItem(path.name, bytes == null, bytes?.size?.toLong() ?: 0, date, hidden = at in hidden)
        }

        override fun folderTime(folder: RemotePath): Long? = if (folderTimes) dates[folder.toString()] else null

        override fun stat(path: RemotePath): RemoteItem? {
            check()
            asked += path.toString()
            before(path.toString())
            return if (entries.containsKey(path.toString())) item(path) else null
        }

        override fun open(path: RemotePath): RemoteReadable {
            check()
            asked += path.toString()
            before(path.toString())
            opened += path.toString()
            val bytes = entries[real(path).toString()] ?: fail(RemoteFailure.NOT_FOUND)
            return object : RemoteReadable {
                override val size = bytes.size.toLong()

                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    check()
                    if (position >= bytes.size) return -1
                    val count = minOf(length, bytes.size - position.toInt())
                    bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                    sent.addAndGet(count.toLong())
                    onSent(path.toString(), position + count)
                    return count
                }

                override fun close() = Unit
            }
        }

        override fun create(path: RemotePath): OutputStream {
            check()
            if (entries.containsKey(path.toString())) fail(RemoteFailure.ALREADY_EXISTS)
            entries[path.toString()] = ByteArray(0)
            return object : ByteArrayOutputStream() {
                override fun close() {
                    entries[path.toString()] = toByteArray()
                }
            }
        }

        override fun createFolder(path: RemotePath) {
            check()
            entries[path.toString()] = null
        }

        override fun move(from: RemotePath, to: RemotePath) {
            check()
            if (entries.containsKey(to.toString())) fail(RemoteFailure.ALREADY_EXISTS)
            if (!entries.containsKey(from.toString())) fail(RemoteFailure.NOT_FOUND)
            entries[to.toString()] = entries.remove(from.toString())
        }

        override fun delete(path: RemotePath, directory: Boolean) {
            check()
            if (!entries.containsKey(path.toString())) fail(RemoteFailure.NOT_FOUND)
            entries.remove(path.toString())
        }

        override fun setModified(path: RemotePath, millis: Long) {
            dates[path.toString()] = millis
        }

        override fun close() {
            if (!closed) open.decrementAndGet()
            closed = true
        }
    }

    private fun real(path: RemotePath): RemotePath {
        var at = RemotePath.Root
        path.segments.forEach { name ->
            at = at.child(name)
            links[at.toString()]?.let { at = RemotePath.parse(it) }
        }
        return at
    }

    private fun fail(failure: RemoteFailure): Nothing = throw RemoteStorageException(failure)
}
