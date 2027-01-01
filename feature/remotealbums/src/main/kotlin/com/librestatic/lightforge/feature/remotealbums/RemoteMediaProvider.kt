package com.librestatic.lightforge.feature.remotealbums

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.media.MediaDataSource
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** Implemented by the application, so the provider and the screens use the same connections. */
interface RemoteAlbumsHost {
    val remoteAlbums: RemoteAlbumsEngine
}

/**
 * Gives remote files an address that the viewer, the editor and the apps the user shares with can open. The
 * address has no server, folder or account in it, and only works for files the app itself has shown.
 */
class RemoteMediaProvider : ContentProvider() {
    private val engine: RemoteAlbumsEngine
        get() = (context!!.applicationContext as RemoteAlbumsHost).remoteAlbums

    override fun onCreate() = true

    override fun getType(uri: Uri): String =
        engine.known(key(uri))?.publicMimeType ?: RemoteMediaTypes.mimeType(uri.lastPathSegment.orEmpty())

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val key = key(uri)
        val size = engine.known(key)?.size ?: engine.originals.cached(key)?.length()
        return MatrixCursor(columns, 1).apply {
            addRow(
                columns.map {
                    when (it) {
                        OpenableColumns.DISPLAY_NAME -> uri.lastPathSegment
                        OpenableColumns.SIZE -> size
                        else -> null
                    }
                }
            )
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        val key = key(uri)
        val ref = engine.known(key)
        (if (ref != null) engine.originals.cached(ref) else engine.originals.cached(key))?.let {
            return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if (ref == null) throw FileNotFoundException("Not available")
        if (Looper.myLooper() == Looper.getMainLooper()) throw FileNotFoundException("Not downloaded yet")
        if (!ref.isStreamed) {
            // Until it is open: from then on it can be read even if it is removed.
            val holder = "open ${opens.incrementAndGet()}"
            engine.cache.hold(holder, setOf(key))
            return try {
                ParcelFileDescriptor.open(engine.originals.fetch(ref) {}, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (error: IOException) {
                throw FileNotFoundException("Not available").apply { initCause(error) }
            } finally {
                engine.cache.hold(holder, emptySet())
            }
        }
        return stream(ref)
    }

    /**
     * A video or an audio file is read from the server as it plays instead of waiting for all of it. When its start is saved it begins
     * from the device, and the server is asked only for what comes after, by the time the player needs it.
     */
    private fun stream(ref: RemoteMediaRef): ParcelFileDescriptor {
        val source =
            try {
                // Another app that closes the file cannot be heard while it waits for a piece of it.
                read(engine, ref, CountedReads(), RemoteStop(engine.sessions), RemoteSteadyFile.ShortLimitMillis)
            } catch (error: IOException) {
                throw FileNotFoundException("Not available").apply { initCause(error) }
            }
        // One thread per open file: a slow server must not hold back another video.
        val thread = HandlerThread("remote-video").apply { start() }
        val callback =
            object : ProxyFileDescriptorCallback() {
                override fun onGetSize() = source.size

                override fun onRead(offset: Long, size: Int, data: ByteArray): Int =
                    try {
                        source.read(offset, data, 0, size).coerceAtLeast(0)
                    } catch (error: IOException) {
                        throw ErrnoException("read", OsConstants.EIO, error)
                    }

                override fun onRelease() {
                    runCatching { source.close() }
                    thread.quitSafely()
                }
            }
        return try {
            context!!
                .getSystemService(StorageManager::class.java)
                .openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(thread.looper))
        } catch (error: IOException) {
            callback.onRelease()
            throw FileNotFoundException("Not available").apply { initCause(error) }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private val opens = AtomicLong()

        /** The server that [uri] is read from; null when it is not an address of this provider. */
        fun connectionOf(context: Context, uri: Uri): String? {
            if (uri.authority != authority(context)) return null
            return (context.applicationContext as RemoteAlbumsHost).remoteAlbums.known(key(uri))?.connectionId
        }

        /**
         * A video or an audio file of a server for this same process, or null when [uri] is something else. The address is for other apps:
         * a process that reads the open file that it serves itself cannot end while a piece is on its way. Blocking. A read
         * that is cut waits for the server and goes on, for up to [RemoteSteadyFile.LimitMillis]; closing it ends that at once.
         */
        fun video(context: Context, uri: Uri): MediaDataSource? {
            if (uri.authority != authority(context)) return null
            val engine = (context.applicationContext as RemoteAlbumsHost).remoteAlbums
            val ref = engine.known(key(uri))?.takeIf { it.isStreamed } ?: return null
            // A plain file is no problem.
            if (engine.originals.cached(ref) != null) return null
            val reads = CountedReads()
            val stop = RemoteStop(engine.sessions)
            return RemoteVideoSource(stop::stop) { read(engine, ref, reads, stop, RemoteSteadyFile.LimitMillis) }.asMedia(reads)
        }

        /** What is saved of a video stays while it is read. */
        private fun read(engine: RemoteAlbumsEngine, ref: RemoteMediaRef, reads: CountedReads, stop: RemoteStop, limitMillis: Long): RemoteReadable {
            // The pieces are counted, not the waits for the server to be back.
            val server = { RemoteBlocks(RemoteSteadyFile(engine.sessions, ref.connectionId, ref.path, stop, limitMillis, around = reads::of)) }
            val holder = "play ${opens.incrementAndGet()}"
            engine.cache.hold(holder, setOf(ref.key))
            val source =
                try {
                    engine.videoStarts.open(ref, server) ?: server()
                } catch (error: IOException) {
                    engine.cache.hold(holder, emptySet())
                    throw error
                }
            return object : RemoteReadable by source {
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    engine.thumbnails.personReads(ref.key, reading = true)
                    try {
                        return source.read(position, buffer, offset, length)
                    } finally {
                        engine.thumbnails.personReads(ref.key, reading = false)
                    }
                }

                override fun close() {
                    try {
                        source.close()
                    } finally {
                        engine.cache.hold(holder, emptySet())
                    }
                }
            }
        }


        private val RemoteMediaRef.isStreamed: Boolean
            get() = kind == MediaKind.Video || isAudio

        private fun key(uri: Uri): String {
            val segments = uri.pathSegments
            val key = segments.firstOrNull()
            if (segments.size != 2 || key == null || !Regex("[0-9a-f]{32}").matches(key)) {
                throw IllegalArgumentException("Unknown address")
            }
            return key
        }

        fun authority(context: Context) = "${context.packageName}.remotemedia"

        fun uri(context: Context, ref: RemoteMediaRef): Uri =
            Uri.Builder().scheme("content").authority(authority(context)).appendPath(ref.key).appendPath(ref.name).build()
    }
}
