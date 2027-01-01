package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import java.io.IOException

/** Ends the waits of a file that is being read, from any thread and without waiting itself. */
internal class RemoteStop(private val sessions: RemoteSessions) {
    @Volatile
    var isSet = false
        private set

    fun stop() {
        isSet = true
        sessions.wake()
    }
}

/**
 * A file that the person is playing. When the connection is cut, whoever reads waits, and it goes on from the same byte
 * over a new one; only without the server for [limitMillis] does it fail. The next read tries again. Creating it waits
 * the same way until the file is open. One reader at a time; [stop] is how another thread ends a wait.
 */
internal class RemoteSteadyFile(
    private val sessions: RemoteSessions,
    private val connectionId: String,
    private val path: RemotePath,
    private val stop: RemoteStop,
    private val limitMillis: Long = LimitMillis,
    private val waits: List<Long> = listOf(1_000, 3_000, 5_000),
    /** Around the file of each connection. */
    private val around: (RemoteReadable) -> RemoteReadable = { it },
) : RemoteReadable {
    private var lease: RemoteSessions.Lease? = null
    private var file: RemoteReadable? = null
    private var known = -1L

    override val size: Long
        get() = known

    init {
        known = steady { it.size }
    }

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = steady { it.read(position, buffer, offset, length) }

    private fun <T> steady(what: (RemoteReadable) -> T): T {
        var goneAt = 0L
        var cuts = 0
        var waited = 0
        // Whether to give up after this failure. The time counts from the first one.
        fun isEnough(): Boolean {
            val now = System.nanoTime() / 1_000_000
            if (cuts + waited == 0) goneAt = now
            return stop.isSet || now - goneAt >= limitMillis
        }
        while (true) {
            if (stop.isSet) throw RemoteStorageException(RemoteFailure.CANCELLED)
            val held =
                lease ?: try {
                    sessions.lease(connectionId, RemoteTurn.First, task = RemoteTask(RemoteActivity.Videos, path.parent)).also { lease = it }
                } catch (error: RemoteStorageException) {
                    if (!error.isLost || isEnough()) throw error
                    sessions.awaitRetry(connectionId, waits[waited.coerceAtMost(waits.lastIndex)]) { stop.isSet }
                    waited++
                    continue
                }
            try {
                val open = file ?: open(held).also { file = it }
                return what(open).also { sessions.worked(connectionId, held) }
            } catch (error: IOException) {
                val cut = sessions.wasCut(connectionId, held, error)
                // To say goodbye on a connection that does not answer would take as long again.
                letGo(politely = !cut)
                if (!cut || isEnough() || cuts == MaxCuts) throw error
                cuts++
            }
        }
    }

    private fun open(held: RemoteSessions.Lease): RemoteReadable {
        val opened = around(held.browser.open(path))
        // The rest of another file would only be noise.
        if (known >= 0 && opened.size != known) {
            runCatching { opened.close() }
            throw IOException("The file changed")
        }
        return opened
    }

    private fun letGo(politely: Boolean) {
        val open = file
        val held = lease
        file = null
        lease = null
        try {
            if (politely) runCatching { open?.close() }
        } finally {
            held?.close()
        }
    }

    /** Gives the connection back. */
    override fun close() = letGo(politely = true)

    companion object {
        const val LimitMillis = 60_000L

        /** For who cannot tell that it does not want it any more. */
        const val ShortLimitMillis = 10_000L

        /** In a row, without a single byte between them. */
        private const val MaxCuts = 4
    }
}
