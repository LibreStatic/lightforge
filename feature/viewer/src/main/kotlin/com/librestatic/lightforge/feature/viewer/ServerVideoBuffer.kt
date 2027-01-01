package com.librestatic.lightforge.feature.viewer

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import java.util.ArrayDeque

/** How fast the server of the video on screen answers. Written while the video loads, read by the player. */
internal class ServerVideoMeter {
    private val samples = ArrayDeque<LongArray>()
    private var bytes = 0L
    private var nanos = 0L

    /** The size of the video while it is read from a server; 0 for any other, which starts and loads as always. */
    @Volatile var videoBytes = 0L
        private set

    @Synchronized
    fun reset() {
        samples.clear()
        bytes = 0
        nanos = 0
        videoBytes = 0
    }

    fun opened(size: Long) {
        videoBytes = size
    }

    @Synchronized
    fun add(readBytes: Long, readNanos: Long) {
        if (readBytes <= 0 || readNanos <= 0) return
        samples += longArrayOf(readBytes, readNanos)
        bytes += readBytes
        nanos += readNanos
        // Only the last seconds: a connection gets better and worse while a video plays.
        while (samples.size > 1 && nanos - samples.first()[1] >= WindowNanos) {
            val old = samples.removeFirst()
            bytes -= old[0]
            nanos -= old[1]
        }
    }

    /** Null until enough was read to tell. */
    @get:Synchronized
    val bytesPerSecond: Long?
        get() = if (bytes < EnoughBytes) null else (bytes * 1_000_000_000.0 / nanos).toLong().coerceAtLeast(1)

    /** Twice as fast as a video of [durationMillis] plays. */
    fun isFasterThan(durationMillis: Long, speed: Float = 1f): Boolean =
        bytesPerSecond?.let { it > videoBytes * 2_000.0 / durationMillis.coerceAtLeast(1) * speed } == true

    private companion object {
        const val WindowNanos = 8_000_000_000L
        const val EnoughBytes = 256 * 1024L
    }
}

/** How much of a video on a server to have before it starts or goes on. */
internal object ServerBufferPlan {
    /** After this long it goes on with what there is: the wait must have an end even with a server that is far too slow. */
    const val LongestWaitMillis = 30_000L

    /** How long to wait for the first measure when the start of the video was already on the device. */
    const val MeasureWaitMillis = 1_500L

    private const val StartMillis = 1_000L
    private const val AfterStallMillis = 2_000L
    private const val MostAfterStallMillis = 30_000L

    /**
     * Milliseconds of the video. With a server that is slower than the video, it is as much as makes the rest arrive
     * before it is needed: the part of the remaining time that the server cannot keep up with.
     */
    fun neededMillis(
        remainingMillis: Long,
        videoBytesPerSecond: Long?,
        serverBytesPerSecond: Long?,
        /** How many times this video has run out so far. */
        stalls: Int,
        /** Whether this wait is because it ran out, and not because it opens or someone moved to another point. */
        ranOut: Boolean,
        playbackSpeed: Float,
        memoryBytes: Long,
    ): Long {
        val least = if (ranOut) (AfterStallMillis shl (stalls - 1).coerceIn(0, 4)).coerceAtMost(MostAfterStallMillis) else StartMillis
        val atSpeed = (least * playbackSpeed).toLong()
        val left = remainingMillis.coerceAtLeast(0)
        if (videoBytesPerSecond == null || videoBytesPerSecond <= 0) return minOf(atSpeed, left)
        val behind = serverBytesPerSecond?.let { server ->
            // Each time it runs out, the measure was too good: trust it less.
            val trusted = server * (0.85 - 0.15 * stalls).coerceAtLeast(0.4)
            left * (1 - trusted / (videoBytesPerSecond * playbackSpeed))
        } ?: 0.0
        val room = memoryBytes * 0.9 / videoBytesPerSecond * 1_000
        return maxOf(atSpeed.toDouble(), behind).coerceAtMost(room).toLong().coerceAtMost(left)
    }

    /** Memory for one video: a quarter of what the app may use. */
    fun memoryBytes(heapBytes: Long): Long = (heapBytes / 4).coerceIn(24L shl 20, 128L shl 20)
}

/**
 * Media3 takes everything with a content address for a file of the device: it starts with one second, and loads again only
 * when one second is left. That is right for a file of the device, which goes through [device] as always. A video of a
 * server, which [meter] knows, loads all the time there is memory for it and waits as [ServerBufferPlan] says.
 */
@OptIn(UnstableApi::class)
internal class ServerVideoLoadControl(
    private val meter: ServerVideoMeter,
    private val device: DefaultLoadControl = DefaultLoadControl(),
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : LoadControl {
    private val window = Timeline.Window()
    private val memory = ServerBufferPlan.memoryBytes(Runtime.getRuntime().maxMemory())

    // Only on the playback thread, but for the reset.
    @Volatile private var stalls = 0
    @Volatile private var waitingSince = NotWaiting

    /** Another video. */
    fun reset() {
        stalls = 0
        waitingSince = NotWaiting
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val size = meter.videoBytes
        if (size <= 0) return device.shouldStartPlayback(parameters)
        val now = clock()
        if (waitingSince == NotWaiting) {
            waitingSince = now
            if (parameters.rebuffering) stalls++
        }
        val waited = now - waitingSince
        val buffered = parameters.bufferedDurationUs / 1_000
        val duration = parameters.durationMillis()
        val server = meter.bytesPerSecond
        val needed = ServerBufferPlan.neededMillis(
            remainingMillis = if (duration == null) Long.MAX_VALUE / 4 else duration - parameters.playbackPositionUs / 1_000,
            videoBytesPerSecond = duration?.let { size * 1_000 / it.coerceAtLeast(1) },
            serverBytesPerSecond = server.takeIf { duration != null },
            stalls = stalls,
            ranOut = parameters.rebuffering,
            playbackSpeed = parameters.playbackSpeed,
            memoryBytes = memory,
        )
        val enough = when {
            // It is not going to play yet, and what is needed keeps coming.
            !parameters.playWhenReady -> buffered >= PausedMillis
            waited >= ServerBufferPlan.LongestWaitMillis -> buffered >= PausedMillis || full(parameters.playerId)
            server == null && waited < ServerBufferPlan.MeasureWaitMillis -> false
            else -> buffered >= needed || full(parameters.playerId)
        }
        if (enough) {
            if (parameters.playWhenReady) {
                Log.i(Tag, "server video: waited $waited ms, has $buffered ms of $needed, stalls $stalls, server ${server?.div(1_024)} KB/s")
            }
            waitingSince = NotWaiting
        }
        return enough
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val size = meter.videoBytes
        // Asked first in any case: it keeps an account of its own.
        val asDevice = device.shouldContinueLoading(parameters)
        if (size <= 0) return asDevice
        if (full(parameters.playerId) || lowMemory()) return false
        val duration = parameters.durationMillis() ?: return parameters.bufferedDurationUs < FastServerUs
        val fast = meter.isFasterThan(duration, parameters.playbackSpeed)
        return !fast || parameters.bufferedDurationUs < FastServerUs
    }

    private fun full(player: PlayerId) = device.getAllocator(player).totalBytesAllocated >= memory

    private fun lowMemory(): Boolean = Runtime.getRuntime().run { maxMemory() - totalMemory() + freeMemory() < SpareBytes }

    private fun LoadControl.Parameters.durationMillis(): Long? {
        if (timeline.isEmpty) return null
        return timeline.getWindow(0, window).durationUs.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1_000)
    }

    override fun onPrepared(playerId: PlayerId) = device.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = device.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = device.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = device.onReleased(playerId)

    override fun getAllocator(playerId: PlayerId): Allocator = device.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = device.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean = device.retainBackBufferFromKeyframe(playerId)

    private companion object {
        const val Tag = "VideoPlayback"
        const val NotWaiting = -1L
        const val PausedMillis = 1_000L
        const val FastServerUs = 60_000_000L
        const val SpareBytes = 32L shl 20
    }
}
