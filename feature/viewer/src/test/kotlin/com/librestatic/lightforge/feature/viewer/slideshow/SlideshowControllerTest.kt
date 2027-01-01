package com.librestatic.lightforge.feature.viewer.slideshow

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SlideshowControllerTest {
    private val entries = listOf(
        SlideshowEntry("p1", false),
        SlideshowEntry("v1", true),
        SlideshowEntry("p2", false),
    )

    private fun TestScope.controller(
        repeat: Boolean = true,
        interval: Long = 5_000L,
        items: List<SlideshowEntry> = entries,
        initiallyPaused: Boolean = false,
    ) = SlideshowController(SlideshowPlan(items, false, true, repeat), this, interval, initiallyPaused)

    @Test
    fun aPhotoAdvancesAfterTheIntervalOnceItIsShown() = runTest {
        val controller = controller()
        controller.onItemReady()
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun theClockWaitsForTheItemToBeReady() = runTest {
        val controller = controller()
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.close()
    }

    @Test
    fun aVideoAdvancesOnlyWhenItsPlaybackEnds() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        advanceTimeBy(120_000L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.onVideoEnded()
        assertEquals(2, controller.state.value.index)
        controller.close()
    }

    @Test
    fun aVideoEndWhileManuallyPausedIsConsumedOnceOnResume() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.pause()
        controller.onVideoEnded()
        controller.onVideoEnded()
        assertEquals(1, controller.state.value.index)
        assertEquals(1, controller.state.value.generation)
        controller.resume()
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(2, controller.state.value.index)
        controller.onItemReady()
        advanceTimeBy(5_001L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.close()
    }

    @Test
    fun pausingStopsTheClockAndResumingRestartsTheInterval() = runTest {
        val controller = controller()
        controller.onItemReady()
        advanceTimeBy(3_000L)
        controller.pause()
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        assertTrue(controller.state.value.paused)
        controller.resume()
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        assertFalse(controller.state.value.paused)
        controller.close()
    }

    @Test
    fun backgroundPausesTheClockAndRestartsTheIntervalWhenItReturns() = runTest {
        val controller = controller()
        controller.onItemReady()
        advanceTimeBy(3_000L)
        controller.setBackgrounded(true)
        assertTrue(controller.state.value.paused)
        assertFalse(controller.manuallyPaused)
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.setBackgrounded(false)
        assertFalse(controller.state.value.paused)
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun optionsPauseAndBackgroundStayPausedUntilBothEnd() = runTest {
        val controller = controller()
        controller.onItemReady()
        controller.setBackgrounded(true)
        controller.setSuspended(true)
        controller.setBackgrounded(false)
        assertTrue(controller.state.value.paused)
        assertFalse(controller.manuallyPaused)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.setSuspended(false)
        assertFalse(controller.state.value.paused)
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun suspendedAndBackgroundAreClearedInEitherOrder() = runTest {
        val controller = controller()
        controller.onItemReady()
        controller.setSuspended(true)
        controller.setBackgrounded(true)
        controller.setSuspended(false)
        assertTrue(controller.state.value.paused)
        controller.setBackgrounded(false)
        assertFalse(controller.state.value.paused)
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun manualPauseSurvivesBackgroundAndSuspension() = runTest {
        val controller = controller()
        controller.onItemReady()
        controller.pause()
        controller.setBackgrounded(true)
        controller.setSuspended(true)
        controller.setBackgrounded(false)
        controller.setSuspended(false)
        assertTrue(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.setBackgrounded(true)
        controller.resume()
        assertFalse(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.setBackgrounded(false)
        assertFalse(controller.state.value.paused)
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun closingOptionsKeepsAManualPause() = runTest {
        val controller = controller()
        controller.onItemReady()
        controller.setSuspended(true)
        controller.pause()
        controller.setSuspended(false)
        assertTrue(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.resume()
        assertFalse(controller.state.value.paused)
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun togglePauseOnlyChangesTheManualIntent() = runTest {
        val controller = controller()
        controller.setBackgrounded(true)
        assertTrue(controller.state.value.paused)
        controller.togglePause()
        assertTrue(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        controller.togglePause()
        assertFalse(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        controller.setBackgrounded(false)
        assertFalse(controller.state.value.paused)
    }

    @Test
    fun initiallyPausedRestoresTheManualIntent() = runTest {
        val controller = controller(initiallyPaused = true)
        assertTrue(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        controller.onItemReady()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        controller.setBackgrounded(true)
        controller.setBackgrounded(false)
        assertTrue(controller.manuallyPaused)
        assertTrue(controller.state.value.paused)
        controller.resume()
        assertFalse(controller.manuallyPaused)
        assertFalse(controller.state.value.paused)
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        advanceTimeBy(2L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun unchangedEffectivePauseDoesNotRestartTheTimer() = runTest {
        val controller = controller()
        controller.onItemReady()
        advanceTimeBy(4_000L)
        controller.setBackgrounded(false)
        controller.setSuspended(false)
        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun aVideoEndWhileBackgroundedIsConsumedWhenTheBackgroundPauseClears() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.setBackgrounded(true)
        controller.onVideoEnded()
        assertEquals(1, controller.state.value.index)
        assertEquals(1, controller.state.value.generation)
        controller.setBackgrounded(false)
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        controller.close()
    }

    @Test
    fun aVideoEndWhileSuspendedIsConsumedWhenTheSuspensionClears() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.setSuspended(true)
        controller.onVideoEnded()
        assertEquals(1, controller.state.value.index)
        assertEquals(1, controller.state.value.generation)
        controller.setSuspended(false)
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        controller.close()
    }

    @Test
    fun aVideoEndWaitsForEveryPauseToClearAndIsConsumedOnce() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.pause()
        controller.setBackgrounded(true)
        controller.setSuspended(true)
        controller.onVideoEnded()
        controller.onVideoEnded()
        assertEquals(1, controller.state.value.index)
        controller.resume()
        assertTrue(controller.state.value.paused)
        assertEquals(1, controller.state.value.index)
        controller.setBackgrounded(false)
        assertTrue(controller.state.value.paused)
        assertEquals(1, controller.state.value.index)
        controller.setSuspended(false)
        assertFalse(controller.state.value.paused)
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        controller.close()
    }

    @Test
    fun withoutRepeatTheLastItemFinishesTheSlideshow() = runTest {
        val controller = controller(repeat = false, items = listOf(SlideshowEntry("p1", false), SlideshowEntry("p2", false)))
        controller.onItemReady()
        advanceTimeBy(5_001L)
        runCurrent()
        controller.onItemReady()
        advanceTimeBy(5_001L)
        runCurrent()
        assertTrue(controller.state.value.finished)
        assertEquals("p2", controller.lastShownId)
    }

    @Test
    fun withRepeatTheLastItemWrapsToTheFirst() = runTest {
        val controller = controller(items = listOf(SlideshowEntry("p1", false), SlideshowEntry("p2", false)))
        controller.next()
        controller.next()
        assertEquals(0, controller.state.value.index)
        assertFalse(controller.state.value.finished)
        assertEquals(2, controller.state.value.generation)
        controller.close()
    }

    @Test
    fun aSingleItemThatRepeatsStillStartsAnotherRound() = runTest {
        val controller = controller(items = listOf(SlideshowEntry("p1", false)))
        controller.onItemReady()
        advanceTimeBy(5_001L)
        runCurrent()
        assertEquals(0, controller.state.value.index)
        assertEquals(1, controller.state.value.generation)
        controller.close()
    }

    @Test
    fun failedItemsAreSkippedAndAnAllFailingSlideshowFinishes() = runTest {
        val controller = controller()
        controller.onItemFailed()
        assertEquals(1, controller.state.value.index)
        controller.onItemFailed()
        assertEquals(2, controller.state.value.index)
        controller.onItemFailed()
        assertTrue(controller.state.value.finished)
    }

    @Test
    fun aShownItemResetsTheFailureCount() = runTest {
        val controller = controller()
        controller.onItemFailed()
        controller.onItemReady()
        controller.onItemFailed()
        controller.onItemFailed()
        assertFalse(controller.state.value.finished)
        controller.close()
    }

    @Test
    fun previousGoesBackAndTogglesKeepTheirState() = runTest {
        val controller = controller()
        controller.next()
        controller.previous()
        assertEquals(0, controller.state.value.index)
        controller.toggleControls()
        assertTrue(controller.state.value.controlsVisible)
        controller.toggleControls()
        assertFalse(controller.state.value.controlsVisible)
        controller.togglePause()
        assertTrue(controller.state.value.paused)
        controller.togglePause()
        assertFalse(controller.state.value.paused)
    }

    @Test
    fun aNewIntervalAppliesToTheItemOnScreen() = runTest {
        val controller = controller(interval = 30_000L)
        controller.onItemReady()
        controller.setIntervalMillis(3_000L)
        advanceTimeBy(3_001L)
        runCurrent()
        assertEquals(1, controller.state.value.index)
        controller.close()
    }

    @Test
    fun lastShownIdIsNullUntilAnItemIsReady() = runTest {
        val controller = controller()
        assertNull(controller.lastShownId)
        controller.onItemFailed()
        assertNull(controller.lastShownId)
        controller.onItemReady()
        assertEquals("v1", controller.lastShownId)
        controller.close()
    }

    @Test
    fun lastShownIdStaysOnThePreviousItemWhileTheNextOneLoads() = runTest {
        val controller = controller()
        controller.onItemReady()
        assertEquals("p1", controller.lastShownId)
        controller.next()
        assertEquals("p1", controller.lastShownId)
        controller.onItemReady()
        assertEquals("v1", controller.lastShownId)
        controller.close()
    }

    @Test
    fun lastShownIdStaysOnThePreviousItemWhenAnItemFails() = runTest {
        val controller = controller()
        controller.onItemReady()
        controller.next()
        controller.onItemFailed()
        assertEquals(2, controller.state.value.index)
        assertEquals("p1", controller.lastShownId)
        controller.onItemReady()
        assertEquals("p2", controller.lastShownId)
        controller.close()
    }

    @Test
    fun lastShownIdStaysNullWhenEveryItemFails() = runTest {
        val controller = controller()
        controller.onItemFailed()
        controller.onItemFailed()
        controller.onItemFailed()
        assertTrue(controller.state.value.finished)
        assertNull(controller.lastShownId)
    }

    @Test
    fun lastShownIdStaysNullForAnEmptySlideshow() = runTest {
        val controller = controller(items = emptyList())
        assertNull(controller.lastShownId)
        controller.onItemFailed()
        controller.onItemReady()
        assertEquals(0, controller.state.value.index)
        assertNull(controller.lastShownId)
        controller.close()
    }

    @Test
    fun lastShownIdKeepsTheLastReadyItemWhenTheNextOneFailsAndFinishes() = runTest {
        val controller = controller(
            repeat = false,
            items = listOf(SlideshowEntry("p1", false), SlideshowEntry("v1", true)),
        )
        controller.onItemReady()
        controller.next()
        controller.onItemFailed()
        assertTrue(controller.state.value.finished)
        assertEquals("p1", controller.lastShownId)
        controller.onItemReady()
        assertEquals("p1", controller.lastShownId)
        controller.close()
    }

    @Test
    fun aDeferredVideoEndOnTheLastItemFinishesWhenUnpaused() = runTest {
        val controller = controller(
            repeat = false,
            items = listOf(SlideshowEntry("p1", false), SlideshowEntry("v1", true)),
        )
        controller.onItemReady()
        controller.next()
        controller.onItemReady()
        assertEquals("v1", controller.lastShownId)
        controller.pause()
        controller.onVideoEnded()
        assertFalse(controller.state.value.finished)
        assertEquals(1, controller.state.value.index)
        controller.resume()
        assertTrue(controller.state.value.finished)
        assertFalse(controller.state.value.paused)
        assertEquals(1, controller.state.value.index)
        assertEquals("v1", controller.lastShownId)
        controller.close()
    }

    @Test
    fun navigationDiscardsADeferredVideoEnd() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.pause()
        controller.onVideoEnded()
        controller.next()
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        controller.resume()
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        controller.close()
    }

    @Test
    fun previousDiscardsADeferredVideoEnd() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.pause()
        controller.onVideoEnded()
        controller.previous()
        assertEquals(0, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        controller.resume()
        assertEquals(0, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        controller.close()
    }

    @Test
    fun anItemFailureDiscardsADeferredVideoEnd() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.pause()
        controller.onVideoEnded()
        controller.onItemFailed()
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        controller.resume()
        assertEquals(2, controller.state.value.index)
        assertEquals(2, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        controller.close()
    }

    @Test
    fun resumingAPausedVideoWithoutAnEndKeepsTheSameItem() = runTest {
        val controller = controller()
        controller.next()
        controller.onItemReady()
        controller.pause()
        controller.resume()
        assertEquals(1, controller.state.value.index)
        assertEquals(1, controller.state.value.generation)
        assertFalse(controller.state.value.paused)
        controller.onVideoEnded()
        assertEquals(2, controller.state.value.index)
        controller.close()
    }
}
