package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.librestatic.lightforge.core.model.ServerReads

/**
 * Implemented by the application for the videos that it serves itself. Other apps read them through an open file that
 * asks this process for each piece. This process must never do that: if it ends in the middle, the system waits for an
 * answer that nobody gives, the process cannot go away and the app does not open again until the phone restarts.
 */
interface OwnVideos {
    /** Null when [uri] is not one of them. Blocking. */
    fun ownVideo(uri: Uri): MediaDataSource?

    /** Whether [uri] is a video of a server. Does not block. */
    fun isServerVideo(uri: Uri): Boolean = false

    /** Whether the server of [uri] has stopped answering, so a failure to play it says nothing about the file. */
    fun isServerGone(uri: Uri): Boolean = false

    /** The person asks for the server of [uri] to be tried again at once. */
    fun tryServerAgain(uri: Uri) = Unit
}

/** The video at [uri] when this app serves it itself, for whoever would open the address; null for any other. Blocking. */
fun Context.ownVideo(uri: Uri): MediaDataSource? = (applicationContext as? OwnVideos)?.ownVideo(uri)

/** Reads the videos of [OwnVideos] in this process, and anything else as always. */
@UnstableApi
internal class OwnVideoDataSource(
    private val own: (Uri) -> MediaDataSource?,
    private val other: DataSource,
    /** Learns how fast the server is, for the player that decides how much to have before it starts. */
    private val meter: ServerVideoMeter? = null,
) : DataSource {
    class Factory(
        context: Context,
        private val meter: ServerVideoMeter? = null,
        private val openVideo: (Uri) -> MediaDataSource? = context::ownVideo,
    ) : DataSource.Factory {
        private val others = DefaultDataSource.Factory(context)

        override fun createDataSource(): DataSource = OwnVideoDataSource(openVideo, others.createDataSource(), meter)
    }

    private var source: MediaDataSource? = null
    private var address: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var countedBytes = 0L
    private var countedNanos = 0L

    override fun addTransferListener(transferListener: TransferListener) = other.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val mine = own(dataSpec.uri) ?: return other.open(dataSpec)
        source = mine
        address = dataSpec.uri
        val size = mine.size
        countedBytes = 0
        countedNanos = 0
        if (mine is ServerReads) meter?.opened(size)
        if (dataSpec.position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        position = dataSpec.position
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) size - position else minOf(dataSpec.length, size - position)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val mine = source ?: return other.read(buffer, offset, length)
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = mine.readAt(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        // Shorter than the server said.
        if (count <= 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        if (mine is ServerReads) {
            val bytes = mine.serverBytes
            val nanos = mine.serverNanos
            meter?.add(bytes - countedBytes, nanos - countedNanos)
            countedBytes = bytes
            countedNanos = nanos
        }
        position += count
        remaining -= count
        return count
    }

    override fun getUri(): Uri? = address ?: other.uri

    override fun getResponseHeaders(): Map<String, List<String>> = if (source == null) other.responseHeaders else emptyMap()

    override fun close() {
        val mine = source ?: return other.close()
        source = null
        address = null
        mine.close()
    }
}
