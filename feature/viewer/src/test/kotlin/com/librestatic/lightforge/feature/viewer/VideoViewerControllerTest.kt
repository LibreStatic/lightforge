package com.librestatic.lightforge.feature.viewer

import android.net.Uri
import android.view.SurfaceView
import androidx.media3.common.Effect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
    fun goingBackAfterTheEndDoesNotPlayByItself() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        val before = engine.pauses
        engine.listener?.onEnded()
        assertEquals("the player would go on after any seek", before + 1, engine.pauses)
        controller.beginScrubbing()
        controller.seekTo(3_000)
        controller.endScrubbing()
        assertEquals(before + 1, engine.pauses)
        assertEquals(3_000L, engine.lastSeek)
    }

    @Test
    fun draggingToTheEndAndBackGoesOnPlaying() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        val before = engine.pauses
        controller.beginScrubbing()
        controller.seekTo(10_000)
        engine.listener?.onEnded()
        controller.seekTo(3_000)
        controller.endScrubbing()
        assertEquals(before, engine.pauses)

        controller.beginScrubbing()
        engine.listener?.onEnded()
        controller.endScrubbing()
        assertEquals(before + 1, engine.pauses)
    }

    @Test
    fun aServerThatStoppedAnsweringOffersToGoOnFromWhereItWas() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        var asked = 0
        controller.isServerGone = { true }
        controller.tryServerAgain = { asked++ }
        controller.select(android.net.fakeUri(), autoplay = true)
        engine.listener?.onReady(60_000L, true)
        engine.position = 28_000L
        engine.listener?.onFailure(2_000, unsupported = false, damaged = false, durationMillis = 60_000L)
        assertTrue((controller.state.value as VideoViewerState.Failure).connectionLost)

        val played = engine.plays
        controller.retry()

        assertEquals(1, asked)
        assertTrue(controller.state.value is VideoViewerState.Loading)
        assertEquals(28_000L, engine.lastSeek)
        assertEquals(played + 1, engine.plays)
    }

    @Test
    fun aDamagedFileIsStillCalledDamaged() {
        fun failure(errorCode: Int, damaged: Boolean, serverGone: Boolean): VideoViewerState.Failure {
            val engine = FakeVideoEngine()
            val controller = VideoViewerController(engine)
            controller.isServerGone = { serverGone }
            controller.select(android.net.fakeUri())
            engine.listener?.onFailure(errorCode, unsupported = false, damaged = damaged, durationMillis = 0L)
            return controller.state.value as VideoViewerState.Failure
        }
        // A broken index, with and without the server; and a reading error while the server answers.
        assertFalse(failure(3_001, damaged = true, serverGone = false).connectionLost)
        assertFalse(failure(3_001, damaged = false, serverGone = true).connectionLost)
        assertFalse(failure(2_000, damaged = false, serverGone = false).connectionLost)
    }

    private fun readyController(engine: FakeVideoEngine, looping: Boolean = false): VideoViewerController {
        val controller = VideoViewerController(engine, initialLooping = looping)
        controller.select(android.net.fakeUri())
        engine.listener?.onReady(10_000L, true)
        return controller
    }

    private fun VideoViewerController.abLoop() = (state.value as VideoViewerState.Ready).abLoop

    @Test
    fun abLoopPointsTakeTheCurrentPositionAndShowInTheReadyState() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)

        engine.position = 2_000
        controller.setLoopA()
        assertEquals(AbLoop(2_000, null), controller.abLoop())
        engine.position = 5_000
        controller.setLoopB()

        assertEquals(AbLoop(2_000, 5_000), controller.abLoop())
        assertEquals(AbLoop(2_000, 5_000), engine.abLoops.last())
    }

    @Test
    fun anActiveAbLoopOverridesTheGlobalLoopAndClearingBringsItBack() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine, looping = true)
        engine.repeatEnabled.clear()

        engine.position = 1_000
        controller.setLoopA()
        engine.position = 3_000
        controller.setLoopB()
        assertEquals(false, engine.repeatEnabled.last())
        controller.setLooping(false)
        controller.setLooping(true)
        assertEquals(false, engine.repeatEnabled.last())

        controller.clearAbLoop()
        assertEquals(AbLoop.None, controller.abLoop())
        assertEquals(AbLoop.None, engine.abLoops.last())
        assertEquals(true, engine.repeatEnabled.last())
    }

    @Test
    fun nudgesMoveThePointsByTheGivenAmount() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        engine.position = 1_000
        controller.setLoopA()
        engine.position = 4_000
        controller.setLoopB()

        controller.nudgeLoopA(AbLoop.NudgeMillis)
        controller.nudgeLoopB(-AbLoop.NudgeMillis)

        assertEquals(AbLoop(1_100, 3_900), controller.abLoop())
        assertEquals(AbLoop(1_100, 3_900), engine.abLoops.last())
    }

    @Test
    fun bIsNeverNudgedPastTheEndOfTheVideo() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        engine.position = 1_000
        controller.setLoopA()
        engine.position = 9_950
        controller.setLoopB()

        controller.nudgeLoopB(AbLoop.NudgeMillis)

        assertEquals(10_000L, controller.abLoop().endMillis)
    }

    @Test
    fun abLoopIsClearedWhenAnotherVideoIsSelected() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine, looping = true)
        engine.position = 1_000
        controller.setLoopA()
        engine.position = 3_000
        controller.setLoopB()

        controller.select(android.net.fakeUri())
        engine.listener?.onReady(8_000L, true)

        assertEquals(AbLoop.None, controller.abLoop())
        assertEquals(AbLoop.None, engine.abLoops.last())
        assertEquals(true, engine.repeatEnabled.last())
    }

    @Test
    fun abLoopDoesNotTouchTheChosenSpeed() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        controller.setChosenSpeed(2f)
        engine.position = 1_000
        controller.setLoopA()
        engine.position = 3_000
        controller.setLoopB()

        assertEquals(2f, controller.chosenSpeed)
        assertEquals(2f, (controller.state.value as VideoViewerState.Ready).playbackSpeed)
        assertEquals(2f, engine.speeds.last())
    }

    @Test
    fun abLoopIsReappliedToTheEngineAfterARecoveryRebuild() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine, looping = true)
        engine.position = 1_000
        controller.setLoopA()
        engine.position = 3_000
        controller.setLoopB()
        engine.abLoops.clear()
        engine.repeatEnabled.clear()

        // 4001 is a decoder error, so the first recovery step rebuilds the player.
        engine.listener?.onFailure(4001, false)

        assertEquals(1, engine.rebuilds)
        assertEquals(listOf(AbLoop(1_000, 3_000)), engine.abLoops)
        assertEquals(listOf(false), engine.repeatEnabled)
        engine.listener?.onReady(10_000L, true)
        assertEquals(AbLoop(1_000, 3_000), controller.abLoop())
    }

    @Test
    fun recoveryWhileHandedOverEndsTheBackgroundSessionAndStaysPaused() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        engine.listener?.onReady(10_000L, true)
        assertNotNull(controller.beginBackgroundAudio("clip", null))
        assertTrue(controller.isBackgroundAudio)

        engine.listener?.onFailure(4001, false)

        assertFalse(controller.isBackgroundAudio)
        assertEquals(1, engine.exitedBackground)
        assertEquals(1, engine.rebuilds)
        assertEquals(0, engine.plays)
    }

    @Test
    fun failureWhileHandedOverEndsTheBackgroundSession() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        engine.listener?.onReady(10_000L, true)
        controller.beginBackgroundAudio("clip", null)

        // Not a recoverable error: the failure is shown and the session is gone.
        engine.listener?.onFailure(1, false)

        assertFalse(controller.isBackgroundAudio)
        assertEquals(1, engine.exitedBackground)
        assertTrue(controller.state.value is VideoViewerState.Failure)
    }

    @Test
    fun abLoopCommandsAfterCloseAreIgnored() {
        val engine = FakeVideoEngine()
        val controller = readyController(engine)
        controller.close()
        val calls = engine.abLoops.size

        controller.setLoopA()

        assertEquals(calls, engine.abLoops.size)
    }

    private fun audio(group: Int, language: String?, selected: Boolean = false) =
        TrackOption("a$group", TrackKind.Audio, group, 0, language, null, selected = selected)

    private fun text(group: Int, language: String?, id: String = "t$group") =
        TrackOption(id, TrackKind.Text, group, 0, language, null)

    @Test
    fun savedLanguagesPickMatchingTracksOncePerVideo() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.preferredAudioLanguage = "es"
        controller.preferredSubtitleLanguage = "en"
        controller.select(android.net.fakeUri())
        val tracks = VideoTracks(
            audio = listOf(audio(0, "en", selected = true), audio(1, "spa")),
            text = listOf(text(2, "en")),
        )

        engine.listener?.onTracksChanged(tracks)
        engine.listener?.onTracksChanged(tracks)

        assertEquals(listOf(1), engine.selectedAudio.map { it.groupIndex })
        assertEquals(listOf(2), engine.selectedText.map { it?.groupIndex })
    }

    @Test
    fun withoutSavedLanguagesTracksAreLeftAlone() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri())

        engine.listener?.onTracksChanged(VideoTracks(listOf(audio(0, "en", true), audio(1, "es")), listOf(text(2, "es"))))

        assertEquals(emptyList<TrackOption>(), engine.selectedAudio)
        assertEquals(emptyList<TrackOption?>(), engine.selectedText)
    }

    @Test
    fun anAlreadyPlayingPreferredTrackIsNotReselected() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.preferredAudioLanguage = "en"
        controller.select(android.net.fakeUri())

        engine.listener?.onTracksChanged(VideoTracks(listOf(audio(0, "en", true), audio(1, "es"))))

        assertEquals(emptyList<TrackOption>(), engine.selectedAudio)
    }

    @Test
    fun pickedLanguagesAreReportedForRemembering() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        val chosen = mutableListOf<Pair<TrackKind, String>>()
        controller.onLanguageChosen = { kind, language -> chosen += kind to language }

        controller.selectAudio(audio(1, "spa"))
        controller.selectSubtitle(text(2, "fr"))
        controller.selectSubtitle(null)
        controller.selectSubtitle(text(3, null))

        assertEquals(listOf(TrackKind.Audio to "es", TrackKind.Text to "fr", TrackKind.Text to ""), chosen)
        assertEquals(listOf("t2", null, "t3"), engine.selectedText.map { it?.id })
    }

    @Test
    fun anAddedSubtitleFileIsShownOnceThePlayerListsIt() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri())

        controller.addSubtitleFile(android.net.fakeUri(), "movie.srt", "application/x-subrip", null, show = true)
        val id = engine.addedSubtitles.single().id
        engine.listener?.onTracksChanged(VideoTracks(text = listOf(text(0, null, id))))

        assertEquals(listOf(id), engine.selectedText.map { it?.id })
    }

    @Test
    fun addingASubtitleFileFindsItUnderItsReloadedIdAndKeepsTheChosenAudio() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri())
        engine.listener?.onTracksChanged(
            VideoTracks(listOf(audio(0, "en"), audio(1, "fr", selected = true)), listOf(text(2, "en"))),
        )

        controller.addSubtitleFile(android.net.fakeUri(), "movie.es.srt", "application/x-subrip", "es", show = true)
        val id = "1:${engine.addedSubtitles.single().id}"
        engine.listener?.onTracksChanged(VideoTracks())
        engine.listener?.onTracksChanged(
            VideoTracks(listOf(audio(0, "en", selected = true), audio(1, "fr")), listOf(text(2, "en"), text(3, "es", id))),
        )

        assertEquals(listOf("fr"), engine.selectedAudio.map { it.language })
        assertEquals(listOf(id), engine.selectedText.map { it?.id })
    }

    @Test
    fun aSidecarFoundLaterKeepsTheSubtitlesOnScreen() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri())
        engine.listener?.onTracksChanged(VideoTracks(text = listOf(text(0, "en"), text(1, "fr").copy(selected = true))))

        controller.addSubtitleFile(android.net.fakeUri(), "movie.es.srt", "application/x-subrip", "es", show = false)
        engine.listener?.onTracksChanged(VideoTracks(text = listOf(text(0, "en"), text(1, "fr"), text(2, "es"))))

        assertEquals(listOf("fr"), engine.selectedText.map { it?.language })
    }

    @Test
    fun anAutomaticSidecarOnlyJoinsThePickerUnlessTheLanguageIsPreferred() {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.select(android.net.fakeUri())

        controller.addSubtitleFile(android.net.fakeUri(), "movie.es.srt", "application/x-subrip", "es", show = false)
        val id = engine.addedSubtitles.single().id
        engine.listener?.onTracksChanged(VideoTracks(text = listOf(text(0, "es", id))))
        assertEquals(emptyList<TrackOption?>(), engine.selectedText)

        controller.preferredSubtitleLanguage = "es"
        controller.addSubtitleFile(android.net.fakeUri(), "movie.es.srt", "application/x-subrip", "es", show = false)
        engine.listener?.onTracksChanged(VideoTracks(text = listOf(text(0, "es", id))))
        assertEquals(listOf(id), engine.selectedText.map { it?.id })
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

internal class FakeVideoEngine : VideoEngine {
    override var listener: VideoEngine.Listener? = null
    val selectedAudio = mutableListOf<TrackOption>()
    val selectedText = mutableListOf<TrackOption?>()
    val addedSubtitles = mutableListOf<ExternalSubtitle>()
    override fun selectAudioTrack(option: TrackOption) { selectedAudio += option }
    override fun selectTextTrack(option: TrackOption?) { selectedText += option }
    override fun addSubtitle(subtitle: ExternalSubtitle) { addedSubtitles += subtitle }
    var position = 0L
    var lastSeek: Long? = null
    var seekMovesPosition = false
    var renderedFrame: Long? = null
    val repeatEnabled = mutableListOf<Boolean>()
    val scrubbingModeChanges = mutableListOf<Boolean>()
    var effectCalls = 0
    override fun setMedia(uri: Uri) = Unit
    override fun prepare() = Unit
    var plays = 0
    override fun play() { plays++ }
    var pauses = 0
    override fun pause() { pauses++ }
    var exitedBackground = 0
    override fun enterBackgroundAudio(title: String?, artwork: ByteArray?): androidx.media3.common.Player? =
        java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.common.Player::class.java.classLoader,
            arrayOf(androidx.media3.common.Player::class.java),
        ) { _, _, _ -> null } as androidx.media3.common.Player
    override fun exitBackgroundAudio() { exitedBackground++ }
    override fun setScrubbingModeEnabled(enabled: Boolean) { scrubbingModeChanges += enabled }
    override fun seekTo(positionMillis: Long) {
        lastSeek = positionMillis
        if (seekMovesPosition) position = positionMillis
    }
    override fun stopAndClear() = Unit
    override fun release() = Unit
    override fun attachSurface(surfaceView: SurfaceView?) = Unit
    override fun setVolume(volume: Float) = Unit
    val speeds = mutableListOf<Float>()
    override fun setPlaybackSpeed(speed: Float) { speeds += speed }
    override fun setRepeatEnabled(enabled: Boolean) { repeatEnabled += enabled }
    val abLoops = mutableListOf<AbLoop>()
    var rebuilds = 0
    override fun rebuild(pipeline: VideoPipeline): Boolean { rebuilds++; return true }
    override fun setAbLoop(loop: AbLoop) { abLoops += loop }
    override fun setVideoEffects(effects: List<Effect>) { effectCalls++ }
    override fun currentPositionMillis(): Long = position
    override fun lastRenderedFrameMillis(): Long? = renderedFrame
}
