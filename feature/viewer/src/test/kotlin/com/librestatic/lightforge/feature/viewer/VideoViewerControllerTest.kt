package com.librestatic.lightforge.feature.viewer

import android.net.Uri
import android.view.SurfaceView
import androidx.media3.common.Effect
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoViewerControllerTest {
    @Test
    fun playbackEndIsReportedToTheOwner() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        var ended = 0
        controller.onPlaybackEnded = { ended++ }

        engine.listener?.onReady(10_000L, true)
        assertEquals(0, ended)
        engine.listener?.onEnded()

        assertEquals(1, ended)
    }

    @Test
    fun refreshingEffectsSeeksPausedFrameAgain() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.position = 1_234L
        engine.listener?.onReady(10_000L, false)

        controller.setVideoEffects(emptyList())

        assertEquals(1_233L, engine.lastSeek)
    }

    @Test
    fun effectsChangedBeforeReadyRedrawTheFirstFrameOnceReady() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.position = 0L

        controller.setVideoEffects(emptyList())
        assertEquals(null, engine.lastSeek)

        engine.listener?.onReady(10_000L, false)
        assertEquals(1L, engine.lastSeek)

        engine.lastSeek = null
        engine.listener?.onReady(10_000L, false)
        assertEquals(null, engine.lastSeek)
    }

    @Test
    fun refreshingEffectsAtEndStaysOnTheLastFrame() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.position = 10_000L
        engine.listener?.onReady(10_000L, false)

        controller.setVideoEffects(emptyList())

        assertEquals(9_999L, engine.lastSeek)
    }

    @Test
    fun repeatedRefreshesDoNotDriftThePausedPosition() {
        val engine = FakeVideoEngine().apply { seekMovesPosition = true }
        val controller = VideoViewerController(engine)
        engine.position = 1_234L
        engine.listener?.onReady(10_000L, false)

        val seeks = List(6) {
            controller.refreshVideoFrame()
            engine.lastSeek
        }

        assertEquals(listOf(1_233L, 1_234L, 1_233L, 1_234L, 1_233L, 1_234L), seeks)
    }

    @Test
    fun refreshSnapsToTheDisplayedFrameInsteadOfThePlaybackPosition() {
        val engine = FakeVideoEngine().apply { seekMovesPosition = true }
        val controller = VideoViewerController(engine)
        // Paused mid-frame: the frame on screen started at 1.201 s.
        engine.position = 1_230L
        engine.renderedFrame = 1_201L
        engine.listener?.onReady(10_000L, false)

        val seeks = List(4) {
            controller.refreshVideoFrame()
            engine.lastSeek
        }

        assertEquals(listOf(1_201L, 1_200L, 1_201L, 1_200L), seeks)
    }

    @Test
    fun staleRenderedFrameTimeIsIgnored() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.position = 5_000L
        engine.renderedFrame = 1_000L
        engine.listener?.onReady(10_000L, false)

        controller.refreshVideoFrame()

        assertEquals(4_999L, engine.lastSeek)
    }

    @Test
    fun changingEffectsDoesNotInterruptPlayback() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.listener?.onReady(10_000L, true)

        controller.setVideoEffects(emptyList())

        assertEquals(null, engine.lastSeek)
    }

    @Test
    fun refreshingUpdatedEffectDoesNotCreateAnotherEffectBoundary() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.position = 1_234L
        engine.listener?.onReady(10_000L, false)

        controller.refreshVideoFrame()

        assertEquals(0, engine.effectCalls)
        assertEquals(1_233L, engine.lastSeek)
    }

    @Test
    fun loopingCanStartEnabledAndBeChangedWithoutRecreatingPlayback() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine, initialLooping = true)

        assertEquals(listOf(true), engine.repeatEnabled)

        controller.setLooping(false)

        assertEquals(listOf(true, false), engine.repeatEnabled)
    }

    @Test
    fun loopingIsDisabledByDefaultForViewerControllers() {
        val engine = FakeVideoEngine()

        VideoViewerController(engine)

        assertEquals(listOf(false), engine.repeatEnabled)
    }

    @Test
    fun relativeSeekIsClampedToPlaybackBounds() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.listener?.onReady(10_000L, true)
        engine.position = 9_500L

        controller.seekBy(2_000L)
        assertEquals(10_000L, engine.lastSeek)

        engine.position = 500L
        controller.seekBy(-2_000L)
        assertEquals(0L, engine.lastSeek)
    }

    @Test
    fun scrubbingModeIsIdempotentAndCleanedUpAcrossTheControllerLifecycle() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)

        controller.beginScrubbing()
        controller.beginScrubbing()
        controller.endScrubbing()
        controller.endScrubbing()
        controller.beginScrubbing()
        controller.close()

        assertEquals(listOf(true, false, true, false), engine.scrubbingModeChanges)
    }

    @Test
    fun commandsOnReleasedControllerAreIgnored() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        engine.listener?.onReady(10_000L, false)
        controller.close()
        engine.lastSeek = null
        val scrubbingChanges = engine.scrubbingModeChanges.size
        val repeatChanges = engine.repeatEnabled.size
        val effectCalls = engine.effectCalls

        controller.play()
        controller.seekTo(500L)
        controller.seekBy(1_000L)
        controller.beginScrubbing()
        controller.setVolume(0.5f)
        controller.setPlaybackSpeed(2f)
        controller.setLooping(true)
        controller.setVideoEffects(emptyList())
        controller.attachSurface(null)

        assertEquals(null, engine.lastSeek)
        assertEquals(scrubbingChanges, engine.scrubbingModeChanges.size)
        assertEquals(repeatChanges, engine.repeatEnabled.size)
        assertEquals(effectCalls, engine.effectCalls)
    }

    @Test
    fun chosenSpeedIsAppliedRememberedAndReappliedOnEveryLoad() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)

        controller.setChosenSpeed(0.5f)
        assertEquals(listOf(0.5f), engine.speeds)

        controller.select(android.net.fakeUri())
        controller.select(android.net.fakeUri())
        assertEquals(listOf(0.5f, 0.5f, 0.5f), engine.speeds)

        engine.listener?.onReady(10_000L, false)
        assertEquals(0.5f, (controller.state.value as VideoViewerState.Ready).playbackSpeed)
        controller.setChosenSpeed(1.5f)
        assertEquals(1.5f, (controller.state.value as VideoViewerState.Ready).playbackSpeed)
        assertEquals(1.5f, controller.chosenSpeed)
    }

    @Test
    fun decoderRecoveryPreservesEditorPreviewSpeed() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine, videoEffectsRequested = true)
        controller.select(android.net.fakeUri())
        engine.listener!!.onReady(10_000L, true)
        controller.setPlaybackSpeed(0.5f)
        engine.listener!!.onFailure(4001, unsupported = false)
        assertEquals(VideoPipeline(videoEffects = true, preferSoftwareDecoder = true), engine.rebuilt)
        assertEquals(0.5f, engine.speeds.last())
        assertEquals(1f, controller.chosenSpeed)
    }

    @Test
    fun rawPlaybackSpeedLeavesTheChosenSpeedAlone() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.setChosenSpeed(0.75f)

        controller.setPlaybackSpeed(2f)

        assertEquals(0.75f, controller.chosenSpeed)
        assertEquals(2f, engine.speeds.last())
    }

    @Test
    fun releasingAFastForwardHoldRestoresTheChosenSpeed() = kotlinx.coroutines.test.runTest {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.setChosenSpeed(0.5f)
        val hold = VideoHoldController(controller, null, this)

        hold.start(com.librestatic.lightforge.core.preferences.VideoHoldAction.FastForward, com.librestatic.lightforge.core.preferences.GestureSettings(), 8f, 1f, 1000f)
        assertEquals(2f, engine.speeds.last())
        hold.end()

        assertEquals(0.5f, engine.speeds.last())
    }
}

private class FakeVideoEngine : VideoEngine {
    override var listener: VideoEngine.Listener? = null
    var position = 0L
    var lastSeek: Long? = null
    var seekMovesPosition = false
    var renderedFrame: Long? = null
    val repeatEnabled = mutableListOf<Boolean>()
    val scrubbingModeChanges = mutableListOf<Boolean>()
    var effectCalls = 0
    override fun setMedia(uri: Uri) = Unit
    override fun prepare() = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun setScrubbingModeEnabled(enabled: Boolean) { scrubbingModeChanges += enabled }
    override fun seekTo(positionMillis: Long) {
        lastSeek = positionMillis
        if (seekMovesPosition) position = positionMillis
    }
    override fun stopAndClear() = Unit
    override fun release() = Unit
    override fun attachSurface(surfaceView: SurfaceView?) = Unit
    override fun setVolume(volume: Float) = Unit
    var rebuilt: VideoPipeline? = null
    override fun rebuild(pipeline: VideoPipeline): Boolean {
        rebuilt = pipeline
        return true
    }
    val speeds = mutableListOf<Float>()
    override fun setPlaybackSpeed(speed: Float) { speeds += speed }
    override fun setRepeatEnabled(enabled: Boolean) { repeatEnabled += enabled }
    override fun setVideoEffects(effects: List<Effect>) { effectCalls++ }
    override fun currentPositionMillis(): Long = position
    override fun lastRenderedFrameMillis(): Long? = renderedFrame
}
