package com.librestatic.lightforge.feature.remotealbums

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Goes through the first [millis] of a video, reading from [source] what a player would need for them. */
fun interface RemoteVideoReader {
    fun read(source: RemoteReadable, millis: Long)
}

/**
 * The parts of a video that its first seconds need: its index, wherever it is in the file, and the first pictures and
 * sound. They are whole blocks of the file, and the player asks the server for any other. Blocking.
 */
class RemoteVideoStarts(
    private val directory: File,
    private val sessions: RemoteSessions,
    private val cache: RemoteCache,
    private val reader: RemoteVideoReader = AndroidVideoReader,
    private val blockBytes: Int = 256 * 1024,
) {
    private val locks = ConcurrentHashMap<String, Any>()

    init {
        cache.keep(RemoteSaved.VideoStarts, directory)
    }

    private val mutableArriving = MutableStateFlow<Set<RemoteMediaRef>>(emptySet())

    /** The videos whose start is being downloaded at this moment: not the ones that wait, for whatever reason. */
    val arriving: StateFlow<Set<RemoteMediaRef>> = mutableArriving.asStateFlow()

    fun has(ref: RemoteMediaRef): Boolean = file(ref).isFile

    /** At most [maxBytes] are asked for; what came until then is of use anyway. [onProgress] stops it by throwing. */
    fun fetch(ref: RemoteMediaRef, maxBytes: Long, onProgress: (Long) -> Unit) {
        synchronized(locks.computeIfAbsent(ref.key) { Any() }) {
            if (has(ref)) return
            val file = file(ref)
            file.parentFile!!.mkdirs()
            val next = File(file.parentFile, "${ref.key}.${RemoteCache.Writing}")
            try {
                val task = RemoteTask(RemoteActivity.VideoStarts, ref.path.parent)
                sessions.useLarge(ref.connectionId, RemoteTurn.Last, large = true, ownWork = true, task) { browser ->
                    mutableArriving.update { it + ref }
                    browser.open(ref.path).use { source ->
                        RandomAccessFile(next, "rw").use { output ->
                            output.setLength(0)
                            val blocks = Recorder(source, output, maxBytes, onProgress)
                            try {
                                reader.read(blocks, StartMillis)
                            } catch (_: IOException) {
                                // Not a video this device can read, or cut at [maxBytes]; why the source stopped is below.
                            } catch (_: RuntimeException) {
                                // The same, from the readers of Android.
                            }
                            blocks.failure?.let { throw it }
                            blocks.finish()
                        }
                    }
                }
                if (!next.renameTo(file)) throw IOException("Could not save the video")
                cache.saved(RemoteSaved.VideoStarts, ref.key, file.length())
            } finally {
                mutableArriving.update { it - ref }
                next.delete()
            }
        }
    }

    /** The whole video: what is saved comes from the device, and [server] is only opened for the rest. Null without a start. */
    fun open(ref: RemoteMediaRef, server: () -> RemoteReadable): RemoteReadable? {
        val file = file(ref).takeIf { it.isFile } ?: return null
        cache.seen(listOf(file))
        return try {
            Started(RandomAccessFile(file, "r"), ref.size, server)
        } catch (_: IOException) {
            null
        }
    }

    fun forgetConnection(connectionId: String) = cache.remove(folder(connectionId))

    fun file(ref: RemoteMediaRef) = File(folder(ref.connectionId), ref.key)

    private fun folder(connectionId: String) = File(directory, remoteKey(connectionId))

    /** Writes every block that is read, and at the end which ones they are. */
    private inner class Recorder(
        private val source: RemoteReadable,
        private val output: RandomAccessFile,
        private val maxBytes: Long,
        private val onProgress: (Long) -> Unit,
    ) : RemoteReadable {
        private val places = LinkedHashMap<Int, Long>()
        private var last: Pair<Int, ByteArray>? = null
        @Volatile var failure: IOException? = null
        override val size = source.size

        @Synchronized
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            failure?.let { throw it }
            if (position < 0 || position >= size) return -1
            val index = (position / blockBytes).toInt()
            val block = last?.takeIf { it.first == index }?.second ?: block(index)?.also { last = index to it } ?: return -1
            val inside = (position % blockBytes).toInt()
            // The next call goes on with the next block.
            val count = minOf(length, block.size - inside)
            block.copyInto(buffer, offset, inside, inside + count)
            return count
        }

        private fun block(index: Int): ByteArray? {
            val start = index.toLong() * blockBytes
            val block = ByteArray(minOf(blockBytes.toLong(), size - start).toInt())
            val saved = places[index]
            if (saved != null) {
                output.seek(saved)
                output.readFully(block)
                return block
            }
            if (output.length() + block.size > maxBytes) return null
            try {
                onProgress(output.length())
                if (!cache.takes(output.length() + block.size)) throw RemoteNoSpaceException()
                var filled = 0
                while (filled < block.size) {
                    val read = source.read(start + filled, block, filled, block.size - filled)
                    if (read <= 0) throw IOException("The video ended early")
                    filled += read
                }
                val place = output.length()
                output.seek(place)
                output.write(block)
                places[index] = place
            } catch (error: IOException) {
                failure = error
                throw error
            }
            return block
        }

        /** Without this at the end, a file is not one of ours. */
        fun finish() {
            output.seek(output.length())
            places.forEach { (index, place) ->
                output.writeInt(index)
                output.writeLong(place)
            }
            output.writeInt(places.size)
            output.writeInt(blockBytes)
            output.writeLong(size)
            output.writeInt(Magic)
        }

        override fun close() = Unit
    }

    /** Fails to open when the file is not complete or is of another version of the video. */
    private class Started(private val file: RandomAccessFile, override val size: Long, private val server: () -> RemoteReadable) :
        RemoteReadable {
        private val places = HashMap<Int, Long>()
        private val blockBytes: Int
        private var rest: RemoteReadable? = null

        init {
            try {
                val end = file.length()
                if (end < TailBytes) throw IOException("Not complete")
                file.seek(end - TailBytes)
                val count = file.readInt()
                blockBytes = file.readInt()
                if (file.readLong() != size || file.readInt() != Magic || blockBytes <= 0) throw IOException("Another video")
                file.seek(end - TailBytes - count * 12L)
                repeat(count) { places[file.readInt()] = file.readLong() }
            } catch (error: IOException) {
                file.close()
                throw error
            }
        }

        @Synchronized
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position < 0 || position >= size) return -1
            val end = minOf(size, position + length)
            var at = position
            while (at < end) {
                val index = (at / blockBytes).toInt()
                val place = places[index]
                val stop = minOf(end, (index + 1L) * blockBytes)
                val count = (stop - at).toInt()
                val into = offset + (at - position).toInt()
                if (place != null) {
                    file.seek(place + at % blockBytes)
                    file.readFully(buffer, into, count)
                    at = stop
                } else {
                    val read = (rest ?: server().also { rest = it }).read(at, buffer, into, count)
                    if (read <= 0) break
                    at += read
                }
            }
            return if (at == position && length > 0) -1 else (at - position).toInt()
        }

        @Synchronized
        override fun close() {
            file.close()
            rest?.close()
        }
    }

    private companion object {
        const val StartMillis = 5_000L
        const val Magic = 0x4c465631
        const val TailBytes = 20
    }
}

/** The readers of Android know every kind of video the device can play, and where each one has its index. */
object AndroidVideoReader : RemoteVideoReader {
    override fun read(source: RemoteReadable, millis: Long) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(
                object : MediaDataSource() {
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int) =
                        if (size == 0) 0 else source.read(position, buffer, offset, size)

                    override fun getSize() = source.size

                    override fun close() = Unit
                }
            )
            for (track in 0 until extractor.trackCount) {
                val type = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()
                if (type.startsWith("video/") || type.startsWith("audio/")) extractor.selectTrack(track)
            }
            while (extractor.sampleTime in 0..millis * 1_000) if (!extractor.advance()) break
        } finally {
            extractor.release()
        }
    }
}
