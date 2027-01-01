@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.librestatic.lightforge.feature.viewer

import android.content.Context
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.datasource.DataSourceException
import androidx.media3.exoplayer.upstream.Loader
import com.librestatic.lightforge.core.model.ServerReads
import java.io.EOFException

/**
 * Decides how far to jump when a stretch of a video cannot be read or decoded. Each failure in a row jumps further,
 * and after a few of them, or near the end, there is nowhere left to go. Playing well for a while starts over, so a
 * video with several damaged stretches gets past all of them.
 */
internal class DamagedStretches {
    private var attempts = 0
    private var lastTarget = 0L

    /** Where playback stood once it was ready after the last jump, which is later than the place asked for. */
    private var landedAt: Long? = null

    /** The user moved, the video started again or it is another one: earlier failures say nothing about this place. */
    fun reset() {
        attempts = 0
        lastTarget = 0
        landedAt = null
    }

    /** The player is ready at [positionMillis]. */
    fun onReady(positionMillis: Long) {
        if (attempts > 0) landedAt = positionMillis
    }

    /**
     * Where to look for the next key frame, or null to give up. [goodUntilMillis] is the last position that played
     * well: the same as [positionMillis] after an error, and earlier when the picture froze while the sound went on.
     */
    fun next(positionMillis: Long, durationMillis: Long, goodUntilMillis: Long = positionMillis): Long? {
        if (durationMillis <= 0) return null
        val landed = landedAt
        if (landed != null && goodUntilMillis - landed >= HealthyMillis) reset()
        val step = StepsMillis.getOrNull(attempts) ?: return null
        val target = maxOf(positionMillis, lastTarget) + step
        if (target > durationMillis - TailMillis) return null
        attempts++
        lastTarget = target
        landedAt = null
        return target
    }

    companion object {
        val StepsMillis = listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L, 16_000L)
        const val HealthyMillis = 2_000L
        const val TailMillis = 200L

        /**
         * Whether the contents of the video caused the error, so that another part of it may still play. Reading errors
         * are not: the file is gone or the connection is, and jumping would only lose good video. [fromServer] also
         * rules out the errors that a connection can cause by ending early or by not answering.
         */
        fun causedBy(errorCode: Int, cause: Throwable?, fromServer: Boolean): Boolean {
            if (errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
            ) return true
            val causes = generateSequence(cause) { it.cause }.take(8).toList()
            if (causes.any { it is DataSourceException }) return false
            val stuck = causes.firstNotNullOfOrNull { it as? StuckPlayerException }
            if (stuck != null) {
                return stuck.stuckType == StuckPlayerException.STUCK_PLAYING_NO_PROGRESS ||
                    (!fromServer && stuck.stuckType == StuckPlayerException.STUCK_BUFFERING_NOT_LOADING)
            }
            // A damaged size inside the file sends the parser past the end of it, or makes it fail in some other way.
            return !fromServer && causes.any { it is EOFException || it is Loader.UnexpectedLoaderException }
        }
    }
}

/**
 * Notices that the picture stopped while the video plays on. Fed only while it is really playing, so waiting for a slow
 * server never counts. Frames that were skipped or dropped count as a working picture.
 */
internal class FrozenPictureWatch {
    enum class Verdict {
        Fine,

        /** No frame for a while. It may be a still scene of a video that has no frames there. */
        Suspect,

        /** The decoder keeps taking in video and gives nothing back. */
        Frozen,
    }

    private var sinceMillis: Long? = null
    private var inputs = 0
    private var outputs = 0

    /** Position when the last frame came out. */
    var goodUntilMillis = 0L
        private set

    /** Grows when the picture moves or [reset] is called, so an answer that arrives late can be told apart. */
    var generation = 0
        private set

    fun reset() {
        sinceMillis = null
        generation++
    }

    fun check(nowMillis: Long, positionMillis: Long, inputs: Int, outputs: Int): Verdict {
        val since = sinceMillis
        if (since == null || outputs != this.outputs || inputs < this.inputs || positionMillis < goodUntilMillis) {
            sinceMillis = nowMillis
            this.inputs = inputs
            this.outputs = outputs
            goodUntilMillis = positionMillis
            generation++
            return Verdict.Fine
        }
        // Both clocks: the speed changes how much video goes by in a second.
        if (nowMillis - since < WallMillis || positionMillis - goodUntilMillis < MediaMillis) return Verdict.Fine
        return if (inputs - this.inputs >= SwallowedInputs) Verdict.Frozen else Verdict.Suspect
    }

    companion object {
        const val WallMillis = 4_000L
        const val MediaMillis = 3_000L

        /** More than a decoder holds while it waits to show a frame that is far ahead. */
        const val SwallowedInputs = 60
    }
}

/** Tells a still scene from a decoder that stopped, by looking for frames that should have been shown. Blocking. */
internal object MissedFrames {
    private const val AfterMillis = 200L
    private const val BeforeMillis = 1_000L
    private const val MaxSamples = 2_000

    /** Whether [uri] has frames between the two positions. False when it cannot be known, and for a video of a server. */
    fun exist(context: Context, uri: Uri, fromMillis: Long, toMillis: Long): Boolean {
        val firstUs = (fromMillis + AfterMillis) * 1_000
        val lastUs = (toMillis - BeforeMillis) * 1_000
        if (lastUs <= firstUs) return false
        var own: MediaDataSource? = null
        val extractor = MediaExtractor()
        return try {
            // The videos that this app serves must never be opened through their address (see OwnVideos).
            own = context.ownVideo(uri)
            when {
                own is ServerReads -> return false
                own != null -> extractor.setDataSource(own)
                else -> extractor.setDataSource(context, uri, null)
            }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return false
            extractor.selectTrack(track)
            extractor.seekTo(firstUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            repeat(MaxSamples) {
                val timeUs = extractor.sampleTime
                // Frames are stored in decoding order, so one a little past the end does not mean the rest are too.
                if (timeUs < 0 || timeUs > lastUs + 1_000_000) return false
                if (timeUs in firstUs..lastUs) return true
                if (!extractor.advance()) return false
            }
            false
        } catch (error: Exception) {
            android.util.Log.w("VideoPlayback", "cannot look for missed frames", error)
            false
        } finally {
            extractor.release()
            runCatching { own?.close() }
        }
    }
}
