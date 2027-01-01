package com.librestatic.lightforge.feature.viewer

import android.net.Uri
import android.view.SurfaceView
import androidx.media3.common.Effect
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.datasource.DataSourceException
import com.librestatic.lightforge.feature.viewer.FrozenPictureWatch.Verdict
import java.io.EOFException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DamagedStretchesTest {
    private val malformed = PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
    private val decoding = PlaybackException.ERROR_CODE_DECODING_FAILED
    private val network = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
    private val unspecifiedIo = PlaybackException.ERROR_CODE_IO_UNSPECIFIED

    @Test
    fun failuresInARowJumpFurtherAndThenGiveUp() {
        val stretches = DamagedStretches()
        val targets = generateSequence { stretches.next(10_000, 600_000) }.take(50).toList()

        assertEquals(listOf(10_500L, 11_500L, 13_500L, 17_500L, 25_500L, 41_500L), targets)
        assertNull(stretches.next(10_000, 600_000))
    }

    @Test
    fun landingFarAwayIsNotPlayingWell() {
        val stretches = DamagedStretches()
        var position = 0L
        var jumps = 0
        // Key frames are ten seconds apart and every one of them fails at once.
        while (true) {
            position = (stretches.next(position, 3_600_000) ?: break) + 10_000
            stretches.onReady(position)
            jumps++
        }
        assertEquals(DamagedStretches.StepsMillis.size, jumps)
    }

    @Test
    fun playingWellForAWhileStartsOver() {
        val stretches = DamagedStretches()
        repeat(DamagedStretches.StepsMillis.size) { stretches.next(1_000, 600_000) }
        stretches.onReady(40_000)

        assertNull(stretches.next(41_000, 600_000))
        assertEquals(42_500L, stretches.next(42_000, 600_000))
    }

    @Test
    fun aFrozenPictureIsNotPlayingWellHoweverLongTheSoundGoesOn() {
        val stretches = DamagedStretches()
        repeat(DamagedStretches.StepsMillis.size) { stretches.next(1_000, 600_000) }
        stretches.onReady(40_000)

        assertNull(stretches.next(50_000, 600_000, goodUntilMillis = 40_100))
    }

    @Test
    fun thereIsNowhereToGoNearTheEndOrWithoutADuration() {
        assertNull(DamagedStretches().next(9_600, 10_000))
        assertNull(DamagedStretches().next(0, 0))
    }

    @Test
    fun onlyTheContentsOfTheVideoCountAsDamage() {
        assertTrue(DamagedStretches.causedBy(malformed, null, fromServer = true))
        assertTrue(DamagedStretches.causedBy(decoding, null, fromServer = true))
        assertTrue(DamagedStretches.causedBy(unspecifiedIo, EOFException(), fromServer = false))
        assertFalse(DamagedStretches.causedBy(unspecifiedIo, EOFException(), fromServer = true))
        assertFalse(DamagedStretches.causedBy(network, IOException(), fromServer = false))
        assertFalse(DamagedStretches.causedBy(unspecifiedIo, DataSourceException(EOFException(), unspecifiedIo), fromServer = false))
    }

    @Test
    fun waitingForAServerIsNeverDamage() {
        val timeout = PlaybackException.ERROR_CODE_TIMEOUT
        fun stuck(type: Int, fromServer: Boolean) =
            DamagedStretches.causedBy(timeout, StuckPlayerException(type, 10_000), fromServer)

        assertFalse(stuck(StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS, fromServer = true))
        assertFalse(stuck(StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS, fromServer = false))
        assertFalse(stuck(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING, fromServer = true))
        assertTrue(stuck(StuckPlayerException.STUCK_PLAYING_NO_PROGRESS, fromServer = false))
    }

    @Test
    fun aDecoderThatTakesVideoAndShowsNothingIsFrozen() {
        val watch = FrozenPictureWatch()
        assertEquals(Verdict.Fine, watch.check(0, 1_000, 10, 5))
        assertEquals(Verdict.Fine, watch.check(3_000, 4_000, 90, 5))
        assertEquals(Verdict.Frozen, watch.check(4_000, 5_000, 120, 5))
        assertEquals(1_000L, watch.goodUntilMillis)
    }

    @Test
    fun aStillSceneIsOnlySuspicious() {
        val watch = FrozenPictureWatch()
        watch.check(0, 1_000, 10, 5)
        assertEquals(Verdict.Suspect, watch.check(20_000, 21_000, 18, 5))
        assertEquals(Verdict.Fine, watch.check(21_000, 22_000, 19, 6))
    }

    @Test
    fun framesSlowMotionAndMovingKeepThePictureFine() {
        val watch = FrozenPictureWatch()
        watch.check(0, 1_000, 10, 5)
        // At an eighth of the speed, eight seconds are one second of video.
        assertEquals(Verdict.Fine, watch.check(8_000, 2_000, 11, 5))
        watch.reset()
        assertEquals(Verdict.Fine, watch.check(30_000, 40_000, 500, 5))
    }

    @Test
    fun aFailureBeforeTheFirstFrameJumpsWithTheDurationOfTheError() {
        val engine = SkippingEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri(), autoplay = true)

        engine.listener?.onFailure(malformed, false, damaged = true, durationMillis = 20_000)

        assertEquals(listOf(500L), engine.skips)
        assertTrue(controller.state.value is VideoViewerState.Loading)
    }

    @Test
    fun aVideoThatNeverPlaysEndsInTheFailure() {
        val engine = SkippingEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri())

        repeat(20) { engine.listener?.onFailure(malformed, false, damaged = true, durationMillis = 600_000) }

        assertEquals(DamagedStretches.StepsMillis.size, engine.skips.size)
        assertEquals(malformed, (controller.state.value as VideoViewerState.Failure).errorCode)
    }

    @Test
    fun skippingNeverStartsAPausedVideo() {
        val engine = SkippingEngine()
        playing(engine).pause()
        val plays = engine.plays

        engine.listener?.onFailure(malformed, false, damaged = true, durationMillis = 60_000)

        assertEquals(1, engine.skips.size)
        assertEquals(plays, engine.plays)
    }

    @Test
    fun movingByHandStartsOver() {
        val engine = SkippingEngine()
        val controller = playing(engine)
        repeat(3) { engine.listener?.onFailure(malformed, false, damaged = true, durationMillis = 60_000) }

        controller.seekTo(5_000)
        engine.listener?.onFailure(malformed, false, damaged = true, durationMillis = 60_000)

        assertEquals(5_500L, engine.skips.last())
    }

    @Test
    fun aLostConnectionIsShownWithoutSkipping() {
        val engine = SkippingEngine()
        val controller = playing(engine)

        engine.listener?.onFailure(network, false, damaged = false, durationMillis = 60_000)

        assertTrue(engine.skips.isEmpty())
        assertTrue(controller.state.value is VideoViewerState.Failure)
    }

    @Test
    fun aVideoThatCannotJumpIsShownAsAFailure() {
        val engine = SkippingEngine().apply { canSkip = false }
        val controller = playing(engine)

        engine.listener?.onFailure(malformed, false, damaged = true, durationMillis = 60_000)

        assertTrue(controller.state.value is VideoViewerState.Failure)
    }

    @Test
    fun decoderErrorsTryTheOtherDecoderFirstAndGoOnPlaying() {
        val engine = SkippingEngine()
        playing(engine)
        val plays = engine.plays
        // The player reports that it stopped before it reports why.
        engine.listener?.onPlayingChanged(false, 60_000)

        engine.listener?.onFailure(decoding, false, damaged = true, durationMillis = 60_000)
        assertEquals(1, engine.rebuilds)
        assertTrue(engine.skips.isEmpty())
        assertEquals(plays + 1, engine.plays)

        engine.listener?.onFailure(decoding, false, damaged = true, durationMillis = 60_000)
        assertEquals(1, engine.rebuilds)
        assertEquals(1, engine.skips.size)
    }

    @Test
    fun aFrozenPictureSkipsButNeverFails() {
        val engine = SkippingEngine()
        val controller = playing(engine)

        repeat(20) { engine.listener?.onPictureFrozen(0, 600_000) }

        assertEquals(DamagedStretches.StepsMillis.size, engine.skips.size)
        assertTrue(controller.state.value is VideoViewerState.Ready)
    }

    @Test
    fun aFrozenPictureDoesNotMoveWhileTheUserIsScrubbing() {
        val engine = SkippingEngine()
        playing(engine).beginScrubbing()

        engine.listener?.onPictureFrozen(0, 600_000)

        assertTrue(engine.skips.isEmpty())
    }

    private fun playing(engine: SkippingEngine): VideoViewerController {
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri(), autoplay = true, startMuted = true)
        engine.listener?.onReady(60_000, true)
        return controller
    }
}

private class SkippingEngine : VideoEngine {
    override var listener: VideoEngine.Listener? = null
    val skips = mutableListOf<Long>()
    var canSkip = true
    var plays = 0
    var rebuilds = 0
    private var position = 0L
    private var wantsToPlay = false
    override fun skipTo(positionMillis: Long): Boolean {
        if (canSkip) skips += positionMillis
        return canSkip
    }
    override fun wantsToPlay(): Boolean = wantsToPlay
    override fun play() { plays++; wantsToPlay = true }
    override fun pause() { wantsToPlay = false }
    override fun seekTo(positionMillis: Long) { position = positionMillis }
    override fun currentPositionMillis(): Long = position
    override fun rebuild(pipeline: VideoPipeline): Boolean { rebuilds++; return true }
    override fun setMedia(uri: Uri) = Unit
    override fun prepare() = Unit
    override fun setScrubbingModeEnabled(enabled: Boolean) = Unit
    override fun stopAndClear() { wantsToPlay = false }
    override fun release() = Unit
    override fun attachSurface(surfaceView: SurfaceView?) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun setRepeatEnabled(enabled: Boolean) = Unit
    override fun setVideoEffects(effects: List<Effect>) = Unit
}
