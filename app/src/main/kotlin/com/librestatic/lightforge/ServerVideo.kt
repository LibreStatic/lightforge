package com.librestatic.lightforge

import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.feature.cast.CastVideoInput
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef
import com.librestatic.lightforge.feature.remotealbums.publicMimeType
import com.librestatic.lightforge.feature.viewer.ownVideo
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * A video of a server for the parts of this app that need more than playing it. Its [address] is for other apps: opening
 * it from this process can leave the process waiting for itself, so everything here reads the server or a plain file.
 */
internal class ServerVideo(
    private val context: Context,
    private val engine: RemoteAlbumsEngine,
    private val ref: RemoteMediaRef,
    private val address: Uri,
) : CastVideoInput {
    override val mimeType get() = ref.publicMimeType

    override fun open(): MediaDataSource {
        engine.show(ref)
        return context.ownVideo(address)
            ?: engine.originals.cached(ref)?.let(::FileVideoSource)
            ?: throw IOException("The video is not available")
    }

    override suspend fun wholeFile(): File {
        engine.cache.hold(Holder, setOf(ref.key))
        return engine.fetchWhole(ref)
    }

    override fun release() = engine.cache.hold(Holder, emptySet())

    private companion object {
        const val Holder = "cast"
    }
}

/** The complete file of [ref], from the server when it is not here yet. Whoever needs it to stay holds it. */
internal suspend fun RemoteAlbumsEngine.fetchWhole(ref: RemoteMediaRef): File {
    val caller = currentCoroutineContext()
    return withContext(Dispatchers.IO) {
        originals.fetch(ref, resume = true) { if (!caller.isActive) throw RemoteStorageException(RemoteFailure.CANCELLED) }
    }
}

private class FileVideoSource(file: File) : MediaDataSource() {
    private val file = RandomAccessFile(file, "r")

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        file.seek(position)
        return file.read(buffer, offset, size)
    }

    override fun getSize() = file.length()

    override fun close() = file.close()
}
