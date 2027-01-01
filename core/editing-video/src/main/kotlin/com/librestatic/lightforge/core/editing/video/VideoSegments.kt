@file:Suppress("UnsafeOptInUsageError")

package com.librestatic.lightforge.core.editing.video

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.EOFException
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToLong

/** When each picture of a video is shown, in the order they are stored, and which ones can be decoded on their own. */
internal class SourceFrames(val timesUs: LongArray, val isKey: BooleanArray) {
    init { require(timesUs.size == isKey.size) }

    companion object {
        /**
         * Reads the times with the same code that later reads the video for the export, so both agree to the
         * microsecond. Null when the video cannot be read this way. [checkActive] stops it by throwing.
         */
        fun read(context: Context, uri: Uri, checkActive: () -> Unit = {}): SourceFrames? {
            val source = DefaultDataSource.Factory(context).createDataSource()
            try {
                var input = source.openAt(uri, 0)
                val extractor = DefaultExtractorsFactory().createExtractors(uri, emptyMap()).firstOrNull { candidate ->
                    try {
                        candidate.sniff(input)
                    } catch (_: EOFException) {
                        false
                    } finally {
                        input.resetPeekPosition()
                    }
                } ?: return null
                val output = FrameTimes()
                extractor.init(output)
                try {
                    val seek = PositionHolder()
                    while (true) {
                        checkActive()
                        when (extractor.read(input, seek)) {
                            Extractor.RESULT_END_OF_INPUT -> break
                            Extractor.RESULT_SEEK -> {
                                source.close()
                                input = source.openAt(uri, seek.position)
                            }
                        }
                    }
                } finally {
                    extractor.release()
                }
                return output.frames()
            } catch (_: IOException) {
                return null
            } finally {
                runCatching { source.close() }
            }
        }

        private fun DataSource.openAt(uri: Uri, position: Long): ExtractorInput {
            val length = open(DataSpec.Builder().setUri(uri).setPosition(position).build())
            return DefaultExtractorInput(this, position, if (length == C.LENGTH_UNSET.toLong()) length else position + length)
        }
    }

    /** Keeps the times of the first video track and throws the rest away. */
    private class FrameTimes : ExtractorOutput {
        private val tracks = LinkedHashMap<Int, Track>()

        override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(id) { Track(type == C.TRACK_TYPE_VIDEO) }
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit

        fun frames(): SourceFrames? = tracks.values.firstOrNull { it.video && it.count > 0 }
            ?.let { SourceFrames(it.times.copyOf(it.count), it.keys.copyOf(it.count)) }

        private class Track(val video: Boolean) : TrackOutput {
            var times = LongArray(if (video) 4_096 else 0)
            var keys = BooleanArray(times.size)
            var count = 0
            private var skip = ByteArray(0)

            override fun format(format: Format) = Unit

            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                if (skip.isEmpty()) skip = ByteArray(32 * 1_024)
                val read = input.read(skip, 0, minOf(length, skip.size))
                if (read == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw EOFException()
                return read
            }

            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)

            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                if (!video) return
                if (count == times.size) {
                    times = times.copyOf(count * 2)
                    keys = keys.copyOf(count * 2)
                }
                times[count] = timeUs
                keys[count] = flags and C.BUFFER_FLAG_KEY_FRAME != 0
                count++
            }
        }
    }
}

/** One stretch of the finished video that is made, and kept, on its own. */
internal data class VideoSegment(
    /** What to read from the source, in its own time. It can reach a little past what is kept, see [keepUntilUs]. */
    val clipStartUs: Long,
    val clipEndUs: Long,
    /** Where the first picture goes in the finished video. */
    val outputStartUs: Long,
    /** Pictures that would land here or later belong to the next segment, or to nobody. */
    val keepUntilUs: Long,
    /** How many pictures belong to it. */
    val frames: Int,
    /** Output time at which reading starts: the effects of this segment see it as zero. */
    val effectOffsetUs: Long,
)

internal object VideoSegmentPlanner {
    /**
     * Cuts [startUs] until [endUs] of a source into stretches of about [targetUs] of output. The result depends only
     * on the arguments, so a run that goes on after a kill finds the same stretches, and together they hold the same
     * pictures as the whole made in one go. Empty when nothing is in range.
     *
     * Cuts are placed on key pictures when there is one nearby, since anything else has to be decoded again from the
     * key picture before it. With [frameRateCap] they are placed on pictures that the cap keeps.
     */
    fun plan(
        source: SourceFrames,
        startUs: Long,
        endUs: Long,
        speed: Float,
        outputOffsetUs: Double,
        targetUs: Long,
        frameRateCap: Int? = null,
    ): List<VideoSegment> {
        val sorted = source.timesUs.sortedArray()
        val shown = sorted.filter { it in startUs until endUs }
        if (shown.isEmpty()) return emptyList()
        fun output(sourceUs: Double) = outputOffsetUs + (sourceUs - startUs) / speed
        val kept = if (frameRateCap == null) shown else keptByCap(shown, startUs, speed, frameRateCap)
        val keys = source.timesUs.filterIndexed { index, _ -> source.isKey[index] }.toHashSet()
        val cuts = cuts(kept, keys, (targetUs * speed.toDouble()).toLong().coerceAtLeast(1L))
        return cuts.mapIndexed { index, from ->
            val to = cuts.getOrNull(index + 1) ?: kept.size
            val first = kept[from]
            val last = kept[to - 1]
            val afterLast = sorted.firstAfter(last)
            val clipStart = when {
                index == 0 -> startUs
                // Exactly on a key picture, so that decoding starts there and not at the one before. A changed speed
                // rounds the times, and then the picture itself could be cut off.
                speed == 1f && first in keys -> first
                else -> middle(checkNotNull(sorted.lastBefore(first)), first)
            }
            // The cap lets a picture go only when it has seen the next one.
            val needed = if (frameRateCap != null && afterLast != null && afterLast < endUs) afterLast else last
            val wanted = when {
                to == kept.size -> endUs
                speed == 1f && needed == last && kept[to] in keys -> kept[to]
                else -> sorted.firstAfter(needed)?.let { middle(needed, it) } ?: endUs
            }
            VideoSegment(
                clipStartUs = clipStart,
                clipEndUs = readUntil(source, needed, wanted),
                outputStartUs = output(first.toDouble()).roundToLong(),
                keepUntilUs = afterLast?.let { output((last + it) / 2.0).roundToLong() } ?: Long.MAX_VALUE,
                frames = to - from,
                effectOffsetUs = output(clipStart.toDouble()).roundToLong(),
            )
        }
    }

    /**
     * The pictures that Media3's frame-rate cap lets through, which depends on each one before: of two neighbours it
     * takes the one closer to one interval after the last taken, and never the very last picture.
     */
    private fun keptByCap(shown: List<Long>, startUs: Long, speed: Float, cap: Int): List<Long> {
        val interval = (1_000_000 / cap.toFloat()).toLong()
        val times = shown.map { ((it - startUs) / speed.toDouble()).roundToLong() }
        val kept = mutableListOf(shown.first())
        var taken = times.first()
        for (index in 2 until shown.size) {
            if (abs(times[index - 1] - taken - interval) < abs(times[index] - taken - interval)) {
                kept += shown[index - 1]
                taken = times[index - 1]
            }
        }
        return kept
    }

    /** Indices into [shown] where a segment starts; the first is 0. */
    private fun cuts(shown: List<Long>, keys: Set<Long>, target: Long): List<Int> {
        val cuts = mutableListOf(0)
        while (true) {
            val from = shown[cuts.last()]
            // A short rest is not worth a segment of its own.
            if (shown.last() - from < target * 3 / 2) return cuts
            val wanted = from + target
            val nearKey = shown.indices.filter { shown[it] in keys && abs(shown[it] - wanted) <= target / 2 }
                .minByOrNull { abs(shown[it] - wanted) }
            cuts += nearKey ?: run {
                // Key pictures far apart: cutting often would decode the same stretch over and over.
                val before = shown.lastOrNull { it in keys && it <= wanted } ?: shown.first()
                val after = shown.firstOrNull { it in keys && it > wanted } ?: shown.last()
                val length = maxOf(target, (after - before) / 4)
                val key = shown.indexOfFirst { it in keys && it > wanted && it <= from + length + target / 2 }
                val at = if (key > 0) key else shown.indexOfFirst { it >= from + length }
                if (at < 0 || shown.last() - shown[at] < target / 2) return cuts
                at
            }
        }
    }

    private fun middle(before: Long, after: Long) = before + (after - before + 1) / 2

    /** The first time after [time], skipping pictures that share it. */
    private fun LongArray.firstAfter(time: Long): Long? = getOrNull(lowerBound(time + 1))
    private fun LongArray.lastBefore(time: Long): Long? = getOrNull(lowerBound(time) - 1)

    private fun LongArray.lowerBound(value: Long): Int {
        var low = 0
        var high = size
        while (low < high) {
            val at = (low + high) ushr 1
            if (this[at] < value) low = at + 1 else high = at
        }
        return low
    }

    /**
     * Where to stop reading so that every picture up to [last] arrives. A reader stops at the first stored picture
     * that is past the end, and pictures can be stored ahead of ones that are shown before them.
     */
    private fun readUntil(source: SourceFrames, last: Long, wanted: Long): Long {
        val lastStored = source.timesUs.indexOfLast { it <= last }
        val latest = (0..lastStored).maxOf { source.timesUs[it] }
        return if (latest < wanted) wanted else latest + 1
    }
}
