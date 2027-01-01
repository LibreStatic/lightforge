package com.librestatic.lightforge.feature.viewer

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The text under the spinner: only for a server, only after 15 seconds in a row. */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerWaitNoticeTest {
    @Test
    fun itShowsAfterFifteenSecondsAndLeavesWithTheWait() = runTest {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        controller.isServerVideo = { true }
        var shown = false
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { controller.longServerWait.collect { shown = it } }
        controller.select(android.net.fakeUri())

        fun waits() {
            engine.listener?.onBufferingChanged(true)
            advanceTimeBy(14_000)
            assertFalse(shown)
            advanceTimeBy(1_001)
            assertEquals(true, shown)
        }
        waits()
        engine.listener?.onBufferingChanged(false)
        assertFalse(shown)
        // Counts from zero again, and leaves with the final message.
        waits()
        engine.listener?.onFailure(2_000, unsupported = false, damaged = false, durationMillis = 0L)
        assertFalse(shown)
        // And when the person leaves the video.
        waits()
        controller.close()
        assertFalse(shown)
    }

    @Test
    fun aVideoOfThePhoneNeverShowsIt() = runTest {
        val engine = FakeVideoEngine()
        val controller = VideoViewerController(engine)
        var shown = false
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { controller.longServerWait.collect { shown = shown || it } }
        controller.select(android.net.fakeUri())
        engine.listener?.onBufferingChanged(true)
        advanceTimeBy(600_000)
        assertFalse(shown)
    }
}
