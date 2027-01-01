@file:Suppress("UnsafeOptInUsageError")

package com.librestatic.lightforge.core.editing.video

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.Format
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Muxer
import androidx.media3.transformer.InAppMp4Muxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * One file to put into a longer one. Its first sample goes at [startUs] and the others keep their distance to it;
 * those that would land at [keepUntilUs] or later are left out. Encoded sound begins with a packet or two before
 * its time zero, which only prepare the decoder: then it is time zero that goes at [startUs].
 */
internal data class Mp4Part(val file: File, val startUs: Long, val keepUntilUs: Long = Long.MAX_VALUE)

/** The parts were not encoded alike, so one track cannot describe all of them. */
internal class Mp4PartsDifferException(message: String) : IOException(message)

/** Puts finished stretches of a video one after the other by copying their samples: nothing is encoded again. */
internal object Mp4Joiner {
    /** [checkActive] is called often and stops the copy by throwing. */
    fun join(video: List<Mp4Part>, audio: Mp4Part?, output: File, checkActive: () -> Unit = {}) {
        require(video.isNotEmpty())
        val videoFormat = video.map { format(it.file, "video/") }.also { formats ->
            formats.forEachIndexed { index, format ->
                if (!format.sameStreamAs(formats.first())) {
                    throw Mp4PartsDifferException("Part $index is ${Format.toLogString(format)}, the first is ${Format.toLogString(formats.first())}")
                }
            }
        }.first()
        val muxer = InAppMp4Muxer.Factory(freshExportMetadataProvider()).create(output.absolutePath)
        var closed = false
        try {
            val pictures = Track(video, "video/", muxer, muxer.addTrack(videoFormat))
            val sound = audio?.let { Track(listOf(it), "audio/", muxer, muxer.addTrack(format(it.file, "audio/"))) }
            pictures.use {
                sound.use {
                    // In time order, so that neither track has to be held in memory until the other catches up.
                    while (true) {
                        checkActive()
                        val pictureTime = pictures.nextTimeUs
                        val soundTime = sound?.nextTimeUs
                        when {
                            pictureTime == null && soundTime == null -> break
                            soundTime == null || (pictureTime != null && pictureTime <= soundTime) -> pictures.copyNext()
                            else -> checkNotNull(sound).copyNext()
                        }
                    }
                }
            }
            closed = true
            muxer.close()
        } finally {
            if (!closed) runCatching { muxer.close() }
        }
    }

    /** How many pictures of [part] would be used. */
    fun countFrames(part: Mp4Part): Int = open(part.file, "video/") { extractor, _ ->
        val first = extractor.sampleTime.coerceAtLeast(0L)
        var count = 0
        while (extractor.sampleTrackIndex >= 0) {
            if (part.startUs + extractor.sampleTime - first < part.keepUntilUs) count++
            if (!extractor.advance()) break
        }
        count
    }

    private fun format(file: File, kind: String): Format =
        open(file, kind) { _, format -> MediaFormatUtil.createFormatFromMediaFormat(format) }

    private fun Format.sameStreamAs(other: Format) = sampleMimeType == other.sampleMimeType && width == other.width &&
        height == other.height && rotationDegrees == other.rotationDegrees && initializationDataEquals(other)

    private inline fun <T> open(file: File, kind: String, use: (MediaExtractor, MediaFormat) -> T): T {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            return use(extractor, extractor.select(kind))
        } finally {
            extractor.release()
        }
    }

    private fun MediaExtractor.select(kind: String): MediaFormat {
        for (index in 0 until trackCount) {
            val format = getTrackFormat(index)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true) {
                selectTrack(index)
                return format
            }
        }
        throw IOException("A finished part has no $kind track")
    }

    /** Reads the samples of [parts] one after the other. */
    private class Track(
        private val parts: List<Mp4Part>,
        private val kind: String,
        private val muxer: Muxer,
        private val id: Int,
    ) : AutoCloseable {
        private var index = -1
        private var extractor: MediaExtractor? = null
        private var firstUs = 0L
        private var buffer = ByteBuffer.allocateDirect(1 shl 20)

        /** Where the next sample goes in the whole, or null after the last one. */
        var nextTimeUs: Long? = null
            private set

        init { openNext() }

        fun copyNext() {
            val source = checkNotNull(extractor)
            val size = source.sampleSize
            if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size.toInt() * 3 / 2)
            buffer.clear()
            val read = source.readSampleData(buffer, 0)
            if (read < 0) throw IOException("A finished part ended early")
            buffer.position(0).limit(read)
            val flags = source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC
            muxer.writeSampleData(
                id,
                buffer,
                BufferInfo(checkNotNull(nextTimeUs), read, if (flags != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0),
            )
            if (source.advance()) find() else openNext()
        }

        /** Leaves the extractor on the next sample that is wanted, in this part or a later one. */
        private fun find() {
            val source = checkNotNull(extractor)
            val part = parts[index]
            // The time cannot tell the end: it is also negative in the packets before time zero.
            while (source.sampleTrackIndex >= 0) {
                val time = part.startUs + source.sampleTime - firstUs
                if (time < part.keepUntilUs) {
                    nextTimeUs = time
                    return
                }
                if (!source.advance()) break
            }
            openNext()
        }

        private fun openNext() {
            extractor?.release()
            extractor = null
            nextTimeUs = null
            if (++index >= parts.size) return
            val source = MediaExtractor().also { extractor = it }
            source.setDataSource(parts[index].file.absolutePath)
            source.select(kind)
            firstUs = source.sampleTime.coerceAtLeast(0L)
            find()
        }

        override fun close() {
            extractor?.release()
            extractor = null
        }
    }
}
