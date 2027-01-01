package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/** There is no room on the device; the message for the user comes from the type. */
class RemoteNoSpaceException : IOException()

/** Who wants a full file. */
enum class RemoteWish {
    /** The person asked for it. */
    Asked,
    /** It comes by itself because it is on screen or near. */
    InView,
    /** It is needed for the picture of a tile that is on screen. */
    Tile,
    /** It comes by itself because it is small, and nobody has looked at it. */
    Small;

    val byItself: Boolean
        get() = this != Asked
}

/**
 * The full files that were opened or got ready, so they are not downloaded again. They live in the cache folder, which
 * Android may empty at any time, within the limit of [cache]. While saving is paused, a file that the person opens is
 * only there as long as somebody holds it. Blocking.
 */
class RemoteOriginals(
    private val directory: File,
    private val sessions: RemoteSessions,
    private val cache: RemoteCache = RemoteCache(null),
    private val freeBytes: () -> Long = { directory.apply { mkdirs() }.usableSpace },
) {
    private val locks = ConcurrentHashMap<String, Any>()

    init {
        cache.keep(RemoteSaved.Originals, directory)
    }

    /** The complete file, which counts as seen now. */
    fun cached(ref: RemoteMediaRef): File? = saved(ref)?.also { cache.seen(listOf(it)) }

    fun has(ref: RemoteMediaRef): Boolean = saved(ref) != null

    /** The complete file, without that counting as looking at it. */
    fun saved(ref: RemoteMediaRef): File? {
        val file = file(ref)
        // Up to version 251 they were all together.
        val before = File(directory, ref.key)
        if (!file.isFile && before.isFile && before.length() == ref.size) {
            file.parentFile!!.mkdirs()
            before.renameTo(file)
        }
        return listOf(file, viewing(ref)).firstOrNull { it.isFile && it.length() == ref.size }
    }

    /** For whoever only has the address: files get these names once they are complete. */
    fun cached(key: String): File? =
        (directory.listFiles().orEmpty().filter { it.isDirectory } + directory)
            .flatMap { listOf(File(it, key), File(it, "$key.${RemoteCache.Viewing}")) }
            .firstOrNull { it.isFile }
            ?.also { cache.seen(listOf(it)) }

    /**
     * [onProgress] gets the bytes read so far and stops the download by throwing. With [resume] what came until then
     * stays apart, under another name, and the next time only the rest is asked for.
     */
    fun fetch(
        ref: RemoteMediaRef,
        wish: RemoteWish = RemoteWish.Asked,
        resume: Boolean = false,
        /** What for. Nobody plays a video from its whole file while it comes. */
        activity: RemoteActivity = if (ref.kind == MediaKind.Video) RemoteActivity.Downloads else RemoteActivity.Photos,
        onProgress: (Long) -> Unit,
    ): File =
        synchronized(locks.computeIfAbsent(ref.key) { Any() }) {
            cached(ref)?.let { return it }
            if (wish.byItself && !cache.takes(ref.size)) throw RemoteNoSpaceException()
            val keep = cache.keeps(ref.size)
            val file = if (keep) file(ref) else viewing(ref)
            file.parentFile!!.mkdirs()
            val part = File(file.parentFile, "${ref.key}.${RemoteCache.Part}")
            val holder = "download ${ref.key}"
            cache.hold(holder, setOf(ref.key))
            val before = part.length()
            try {
                val start = if (before < ref.size) before else 0
                if (freeBytes() < ref.size - start + ReservedBytes) throw RemoteNoSpaceException()
                cache.reserve(ref.size - start).use {
                    download(ref, part, start, wish, activity, onProgress)
                    if (!part.renameTo(file)) throw IOException("Could not save the file")
                }
                if (keep) {
                    if (wish == RemoteWish.Small) cache.unseen(file)
                    cache.saved(RemoteSaved.Originals, ref.key, file.length() - before, if (file.length() < SmallPhotoBytes) 1 else 0)
                } else {
                    cache.temporary(ref.key, file)
                    if (before > 0) cache.saved(RemoteSaved.Originals, ref.key, -before)
                }
                file
            } catch (error: IOException) {
                if (!resume || !keep || error is RemoteNoSpaceException) part.delete()
                cache.saved(RemoteSaved.Originals, ref.key, part.length() - before)
                throw error
            } finally {
                cache.hold(holder, emptySet())
            }
        }

    private fun download(ref: RemoteMediaRef, part: File, start: Long, wish: RemoteWish, activity: RemoteActivity, onProgress: (Long) -> Unit) {
        // The person goes before everything that comes by itself.
        val turn = if (wish == RemoteWish.Asked) RemoteTurn.First else if (wish == RemoteWish.Tile) RemoteTurn.Normal else RemoteTurn.Last
        val large = turn == RemoteTurn.Last
        var from = start
        sessions.useLarge(ref.connectionId, turn, large, ownWork = wish.byItself, RemoteTask(activity, ref.path.parent)) { browser ->
            browser.open(ref.path).use { source ->
                val same = source.size == ref.size
                // It changed after it was listed. Only who asked for it wants it as it is now.
                if (!same && wish.byItself) throw RemoteStorageException(RemoteFailure.CONFLICT)
                val at = if (same) from else 0
                try {
                    FileOutputStream(part, at > 0).use { copy(source, it, at, onProgress) }
                } finally {
                    // Over the next connection only the rest is asked for.
                    from = part.length().takeIf { it < ref.size } ?: 0
                }
            }
        }
    }

    /** Copies the whole file and fails when the server gives fewer bytes than it said. */
    fun copy(ref: RemoteMediaRef, output: OutputStream, onProgress: (Long) -> Unit) {
        cached(ref)?.let { file ->
            file.inputStream().use { it.copyTo(output) }
            onProgress(ref.size)
            return
        }
        if (freeBytes() < ref.size + ReservedBytes) throw RemoteNoSpaceException()
        sessions.lease(ref.connectionId, large = true, task = RemoteTask(RemoteActivity.Downloads, ref.path.parent)).use { lease ->
            lease.browser.open(ref.path).use { copy(it, output, 0, onProgress) }
        }
    }

    private fun copy(readable: RemoteReadable, output: OutputStream, from: Long, onProgress: (Long) -> Unit) {
        val buffer = ByteArray(BufferBytes)
        var position = from
        while (position < readable.size) {
            onProgress(position)
            val read = readable.read(position, buffer, 0, buffer.size)
            // The file is shorter than the server said.
            if (read <= 0) throw RemoteStorageException(RemoteFailure.CONNECTION, answered = true)
            output.write(buffer, 0, read)
            position += read
        }
        onProgress(position)
    }

    fun forgetConnection(connectionId: String) = cache.remove(folder(connectionId))

    private fun folder(connectionId: String) = File(directory, remoteKey(connectionId))

    private fun file(ref: RemoteMediaRef) = File(folder(ref.connectionId), ref.key)

    private fun viewing(ref: RemoteMediaRef) = File(folder(ref.connectionId), "${ref.key}.${RemoteCache.Viewing}")

    private companion object {
        const val BufferBytes = 256 * 1024
        const val ReservedBytes = 100L * 1024 * 1024
    }
}
