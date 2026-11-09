package com.librestatic.lightforge.feature.viewer.pip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerPipStateTest {
    @Test
    fun aspectRatioInsideTheAllowedRangeIsKept() {
        assertEquals(16f / 9f, clampPipAspectRatio(16f / 9f), 0f)
        assertEquals(9f / 16f, clampPipAspectRatio(9f / 16f), 0f)
        assertEquals(1f, clampPipAspectRatio(1f), 0f)
    }

    @Test
    fun aspectRatioOutsideTheAllowedRangeIsClamped() {
        assertEquals(2.39f, clampPipAspectRatio(4f), 0f)
        assertEquals(1f / 2.39f, clampPipAspectRatio(0.1f), 0f)
    }

    @Test
    fun unknownOrInvalidAspectRatioFallsBackToSixteenByNine() {
        val fallback = 16f / 9f
        assertEquals(fallback, clampPipAspectRatio(null), 0f)
        assertEquals(fallback, clampPipAspectRatio(0f), 0f)
        assertEquals(fallback, clampPipAspectRatio(-1f), 0f)
        assertEquals(fallback, clampPipAspectRatio(Float.NaN), 0f)
        assertEquals(fallback, clampPipAspectRatio(Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun actionsAreRewindToggleForwardAndTheToggleFlipsWithPlayback() {
        val playing = pipActions(isPlaying = true)
        val paused = pipActions(isPlaying = false)
        assertEquals(listOf(PipCommand.Rewind10, PipCommand.TogglePlay, PipCommand.Forward10), playing.map { it.command })
        assertEquals(listOf(PipActionIcon.Replay10, PipActionIcon.Pause, PipActionIcon.Forward10), playing.map { it.icon })
        assertEquals(PipActionIcon.Play, paused[1].icon)
    }

    @Test
    fun seekCommandsMoveTenSeconds() {
        assertEquals(-10_000L, PipCommand.Rewind10.seekDeltaMillis)
        assertEquals(10_000L, PipCommand.Forward10.seekDeltaMillis)
        assertEquals(0L, PipCommand.TogglePlay.seekDeltaMillis)
    }

    @Test
    fun canEnterOnlyForAReadyVideoNotShownOnAnotherDisplay() {
        assertTrue(canEnterPip(isVideo = true, hasReadyVideo = true, outerDisplayActive = false))
        assertFalse(canEnterPip(isVideo = false, hasReadyVideo = true, outerDisplayActive = false))
        assertFalse(canEnterPip(isVideo = true, hasReadyVideo = false, outerDisplayActive = false))
        assertFalse(canEnterPip(isVideo = true, hasReadyVideo = true, outerDisplayActive = true))
    }

    @Test
    fun autoEnterNeedsTheSettingAPlayingVideoAndAnEnterableSpec() {
        val playing = PipSpec(16f / 9f, null, isPlaying = true, canEnter = true)
        assertTrue(shouldAutoEnterPip(playing, settingEnabled = true))
        assertFalse(shouldAutoEnterPip(playing, settingEnabled = false))
        assertFalse(shouldAutoEnterPip(playing.copy(isPlaying = false), settingEnabled = true))
        assertFalse(shouldAutoEnterPip(playing.copy(canEnter = false), settingEnabled = true))
        assertFalse(shouldAutoEnterPip(null, settingEnabled = true))
    }

    @Test
    fun fitRectLetterboxesAWideVideoInATallContainer() {
        val rect = fitVideoRect(PipRect(0, 0, 1000, 2000), 2f)
        assertEquals(PipRect(0, 750, 1000, 1250), rect)
    }

    @Test
    fun fitRectPillarboxesATallVideoInAWideContainer() {
        val rect = fitVideoRect(PipRect(100, 0, 1100, 500), 0.5f)
        assertEquals(PipRect(475, 0, 725, 500), rect)
    }

    @Test
    fun fitRectKeepsAnEmptyContainer() {
        val empty = PipRect(0, 0, 0, 0)
        assertEquals(empty, fitVideoRect(empty, 1.5f))
    }

    @Test
    fun controllerPublishesAndClearsTheSpec() {
        val pip = ViewerPipController()
        assertEquals(null, pip.spec.value)
        val spec = PipSpec(1f, null, isPlaying = true, canEnter = true)
        pip.update(spec)
        assertEquals(spec, pip.spec.value)
        assertFalse(pip.isInPip.value)
        pip.setInPip(true)
        assertTrue(pip.isInPip.value)
    }

    @Test
    fun enterRequestIsIgnoredUnlessTheSpecAllowsIt() {
        val pip = ViewerPipController()
        var entered = 0
        pip.enterRequest = { entered++ }
        pip.requestEnter()
        pip.update(PipSpec(1f, null, isPlaying = false, canEnter = false))
        pip.requestEnter()
        assertEquals(0, entered)
        pip.update(PipSpec(1f, null, isPlaying = false, canEnter = true))
        pip.requestEnter()
        assertEquals(1, entered)
    }

    @Test
    fun aHeldControllerNeverAutoEntersWhileAFullScreenSurfaceCoversTheViewer() {
        val pip = ViewerPipController()
        var entered = 0
        pip.enterRequest = { entered++ }
        val playing = PipSpec(16f / 9f, null, isPlaying = true, canEnter = true)
        pip.update(playing)
        assertTrue(shouldAutoEnterPip(pip.spec.value, settingEnabled = true))

        val release = pip.hold()
        assertEquals(null, pip.spec.value)
        // The viewer underneath keeps publishing; nothing gets through while held.
        pip.update(playing)
        assertEquals(null, pip.spec.value)
        assertFalse(shouldAutoEnterPip(pip.spec.value, settingEnabled = true))
        pip.requestEnter()
        assertEquals(0, entered)

        release()
        release()
        pip.update(playing)
        assertTrue(shouldAutoEnterPip(pip.spec.value, settingEnabled = true))
    }

    @Test
    fun overlappingHoldsReleaseOnlyWhenTheLastOneEnds() {
        val pip = ViewerPipController()
        val first = pip.hold()
        val second = pip.hold()
        first()
        pip.update(PipSpec(1f, null, isPlaying = true, canEnter = true))
        assertEquals(null, pip.spec.value)
        second()
        pip.update(PipSpec(1f, null, isPlaying = true, canEnter = true))
        assertTrue(pip.spec.value != null)
    }
}
