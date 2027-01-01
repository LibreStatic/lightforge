package com.librestatic.lightforge.core.remotestorage.browse

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.Closeable
import java.io.OutputStream

/**
 * A folder or file counted from the top of the server (the share for SMB). Segments are kept apart so
 * a name can never be read as a path.
 */
data class RemotePath(val segments: List<String> = emptyList()) {
    init {
        require(segments.size <= MaxDepth && segments.all(::isSafeName))
    }

    val name: String
        get() = segments.lastOrNull().orEmpty()

    val parent: RemotePath?
        get() = if (segments.isEmpty()) null else RemotePath(segments.dropLast(1))

    fun child(name: String) = RemotePath(segments + name)

    /** True for this path itself and for everything below it. */
    fun contains(other: RemotePath): Boolean =
        other.segments.size >= segments.size && other.segments.subList(0, segments.size) == segments

    /** Absolute form with "/" between segments; only for storage, display and protocol requests. */
    override fun toString(): String = "/" + segments.joinToString("/")

    companion object {
        const val MaxDepth = 64
        val Root = RemotePath()

        /** Servers hold names the backup format refuses; browsing only refuses what would change the path. */
        fun isSafeName(name: String): Boolean =
            name.isNotEmpty() && name.length <= 1024 && name != "." && name != ".." &&
                name.none { it == '/' || it.code < 32 || it.code == 127 }

        fun parse(value: String): RemotePath =
            RemotePath(value.replace('\\', '/').split('/').filter { it.isNotEmpty() })
    }
}

data class RemoteItem(
    val name: String,
    val directory: Boolean,
    val size: Long,
    val modifiedMillis: Long,
    /**
     * Leads to another place, maybe outside the folder that lists it. A listing never asks about that place, so
     * whether it is a folder, or its size, is not known.
     */
    val link: Boolean = false,
    /** Where the link says that it leads, as it is written on the server; null when the server does not tell. */
    val target: String? = null,
    /** The server marks it as hidden. A name that starts with a dot is another way of hiding and is not told here. */
    val hidden: Boolean = false,
)

/** [truncated] is true when the folder holds more than was asked for; it is never hidden from the user. */
data class RemoteListing(
    val items: List<RemoteItem>,
    val truncated: Boolean,
    /** The order that the server gave them, or null when they come as they are in the folder. */
    val order: RemoteOrder? = null,
    /** Of what the server sent, when the same server can be asked for it later: see [RemoteBrowser.fingerprint]. */
    val fingerprint: RemoteFingerprint? = null,
)

/** Random access to one file, so a video or a large photo is only read where it is needed. */
interface RemoteReadable : Closeable {
    val size: Long

    /** Fills as much of the range as exists and returns the count; -1 at the end of the file. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * Looks at and, when asked, changes a user's own server. Unlike the backup connection it writes nothing
 * on connect and accepts any file name. Blocking: call it off the main thread.
 */
interface RemoteBrowser : Closeable {
    /** Whether several threads may use it at once; otherwise one caller at a time. */
    val concurrent: Boolean

    /** Whether it opens as many connections as it needs by itself, so that another browser adds nothing. */
    val manyConnections: Boolean
        get() = false

    /** False once the transport is gone and the caller has to connect again. */
    val connected: Boolean

    /** The server ended the connection because of something that the next connection will not do. */
    val lostByAsking: Boolean
        get() = false

    fun list(folder: RemotePath, limit: Int = MaxItems): RemoteListing

    /** The orders that this server can give by itself. It can take asking it once. */
    fun orders(): Set<RemoteOrder.By> = emptySet()

    /**
     * [list] in the [order] that the server can give, for folders of any size. Whether it did is in the answer.
     * [onPart] gets everything that arrived until then, each time more; but it can start over with less when the
     * server fails halfway and is asked in another way. While a server takes long to sort, it gets the first ones as
     * they are in the folder, marked as [RemoteRows.loose]. What it throws ends the reading.
     */
    fun read(
        folder: RemotePath,
        order: RemoteOrder? = null,
        limit: Int = MaxRows,
        onPart: ((RemoteRows) -> Unit)? = null,
    ): RemoteListing = list(folder, limit)

    /**
     * When something was last added to, renamed in or taken out of [folder], with a single request; null when this
     * server does not say it. A file that changed in place, or something inside a folder of it, does not show.
     */
    fun folderTime(folder: RemotePath): Long? = null

    /**
     * What [read] would give as [RemoteListing.fingerprint] now, without sending the listing. Null when the server
     * cannot tell, which says nothing about the folder.
     */
    fun fingerprint(folder: RemotePath, kind: String): RemoteFingerprint? = null

    /** Null when nothing is there. */
    fun stat(path: RemotePath): RemoteItem?

    fun open(path: RemotePath): RemoteReadable

    /** Creates a file that must not exist yet. */
    fun create(path: RemotePath): OutputStream

    fun createFolder(path: RemotePath)

    /** Moves or renames; fails with ALREADY_EXISTS instead of replacing. */
    fun move(from: RemotePath, to: RemotePath)

    /** Removes one file or one EMPTY folder for good. */
    fun delete(path: RemotePath, directory: Boolean)

    /** Keeps the photo's date after an upload where the server allows it. */
    fun setModified(path: RemotePath, millis: Long) = Unit

    companion object {
        /** Up to here a folder is listed complete and in order. */
        const val MaxItems = 100_000

        /** Only so that a folder without end does not fill the memory. */
        const val MaxRows = 1_000_000

        /** How many rows arrive between one call of the listener of [read] and the next, after the first few calls. */
        const val PartRows = 5_000

        /** The first rows are told as soon as there are enough for a screen. */
        const val FirstRows = 200

        /** Whether the listener of [read] is told when there are [rows]. */
        fun isPart(rows: Int) = rows == FirstRows || rows == FirstRows * 5 || rows > 0 && rows % PartRows == 0
    }
}

fun interface RemoteBrowserFactory {
    /** Closes [credentials] in every case. */
    fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteBrowser
}

/**
 * The same listing with every link described as what it leads to, and without the broken ones. It asks for places
 * that can be anywhere on the server: only for a folder where the person set no limit, as the one for the backups.
 */
fun RemoteBrowser.listFollowingLinks(folder: RemotePath, limit: Int = RemoteBrowser.MaxItems): RemoteListing {
    val listing = list(folder, limit)
    val items =
        listing.items.mapNotNull { item ->
            if (!item.link) return@mapNotNull item
            try {
                stat(folder.child(item.name))?.copy(link = true, target = item.target)
            } catch (error: RemoteStorageException) {
                if (!connected) throw error
                null
            }
        }
    return listing.copy(items = items)
}
