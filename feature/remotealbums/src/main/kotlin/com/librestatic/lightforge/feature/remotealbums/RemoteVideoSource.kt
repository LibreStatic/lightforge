package com.librestatic.lightforge.feature.remotealbums

import android.media.MediaDataSource
import com.librestatic.lightforge.core.model.ServerReads
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.util.concurrent.atomic.AtomicLong
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * A video of a server for this same process. The player interrupts whoever reads each time the person moves to another
 * moment, and an interrupted connection is lost, so the connection is used from a thread of its own: the player goes on
 * at once and the piece on its way arrives and is dropped. Creating it waits until the video is open.
 */
internal class RemoteVideoSource(
    /** Ends what the reads are waiting for. */
    private val stop: () -> Unit = {},
    open: () -> RemoteReadable,
) : RemoteReadable {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "remote-video").apply { isDaemon = true } }

    /** Only for [worker]. */
    private var source: RemoteReadable? = null
    override val size: Long

    init {
        size =
            try {
                worker
                    .submit<Long> {
                        val opened = open()
                        source = opened
                        opened.size
                    }.result()
            } catch (error: IOException) {
                close()
                throw error
            }
    }

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= size) return -1
        // The player uses its buffer for something else as soon as it is interrupted.
        val piece = ByteArray(minOf(length, MOST))
        val count = worker.submit<Int> { source!!.read(position, piece, 0, piece.size) }.result()
        if (count > 0) piece.copyInto(buffer, offset, 0, count)
        return count
    }

    override fun close() {
        stop()
        synchronized(worker) {
            if (worker.isShutdown) return
            worker.execute { runCatching { source?.close() } }
            worker.shutdown()
        }
    }

    private fun <T> Future<T>.result(): T =
        try {
            get()
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException().apply { initCause(error) }
        } catch (error: ExecutionException) {
            throw error.cause as? IOException ?: IOException(error.cause)
        }

    private companion object {
        const val MOST = 256 * 1024
    }
}

/** Counts what a server is asked for and how long it takes, for whoever plays the video. */
internal class CountedReads : ServerReads {
    private val bytes = AtomicLong()
    private val nanos = AtomicLong()
    override val serverBytes: Long
        get() = bytes.get()
    override val serverNanos: Long
        get() = nanos.get()

    fun of(source: RemoteReadable): RemoteReadable =
        object : RemoteReadable by source {
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                val from = System.nanoTime()
                val count = source.read(position, buffer, offset, length)
                if (count > 0) {
                    nanos.addAndGet(System.nanoTime() - from)
                    bytes.addAndGet(count.toLong())
                }
                return count
            }
        }
}

internal fun RemoteReadable.asMedia(reads: ServerReads = CountedReads()): MediaDataSource {
    val source = this
    return object : MediaDataSource(), ServerReads by reads {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int) = source.read(position, buffer, offset, size)

        override fun getSize() = source.size

        override fun close() = source.close()
    }
}
