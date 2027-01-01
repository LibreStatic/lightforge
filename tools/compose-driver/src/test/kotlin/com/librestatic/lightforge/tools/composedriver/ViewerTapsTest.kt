package com.librestatic.lightforge.tools.composedriver

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.ViewerTapsLog
import com.librestatic.lightforge.feature.viewer.ViewerTapsPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Taps on the real viewer with photos and videos one after the other. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ViewerTapsTest {
    private val log = ViewerTapsLog()

    @Test
    fun quickSideTapsGoThroughVideosToo() = viewer("PVVPPPP") {
        tapsAt(0.96f, 5)
        assertEquals(5, log.shown)
        tapsAt(0.04f, 5)
        assertEquals(0, log.shown)
    }

    @Test
    fun aVideoThatWasAlreadyThereStillSkips() = viewer("PVVPPPP") {
        tapsAt(0.96f, 1)
        assertEquals(1, log.shown)
        tapsAt(0.96f, 2)
        assertEquals("A double tap changed the item", 1, log.shown)
        assertEquals(40_000L, log.videoPosition)
        // Alone it changes the item after the wait, and the ones that follow it do not wait.
        tapsAt(0.96f, 1)
        assertEquals(2, log.shown)
    }

    @Test
    fun quickTapsAtTheEndOnlyHint() = viewer("PVV") {
        tapsAt(0.96f, 5)
        assertEquals(2, log.shown)
        assertEquals(30_000L, log.videoPosition)
    }

    @Test
    fun aDoubleTapZoomsAVideoWhereTheFingerIs() = viewer("V") {
        val video = onNodeWithContentDescription(activity!!.getString(R.string.viewer_video_description))
        val root = onRoot().fetchSemanticsNode().size
        // Inside a landscape video that has black above and below it, right of its middle and near its top.
        val height = root.width * 9 / 16
        val finger = Offset(root.width * 0.55f, (root.height - height) / 2f + height * 0.2f)
        fun under() = video.fetchSemanticsNode().layoutInfo.coordinates.windowToLocal(finger)
        val before = under()
        onRoot().performTouchInput { click(finger); advanceEventTime(100); click(finger) }
        settle()
        val width = video.fetchSemanticsNode().layoutInfo.coordinates.let { it.localToWindow(Offset(100f, 0f)).x - it.localToWindow(Offset.Zero).x } / 100f
        assertEquals(2.5f, width, 0.01f)
        val after = under()
        assertTrue("Under the finger was $before and is $after", (after - before).getDistance() < 2f)
    }

    @Test
    fun theTimesOverTheFrameStripSkipAndThePlayButtonKeepsItsSize() = viewer("V") {
        onNodeWithTag("viewer-time-forward").performClick()
        settle()
        assertEquals(40_000L, log.videoPosition)
        onNodeWithTag("viewer-time-back").performClick()
        onNodeWithTag("viewer-time-back").performClick()
        settle()
        assertEquals(20_000L, log.videoPosition)
        onNodeWithContentDescription(activity!!.getString(R.string.viewer_play))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    private fun viewer(kinds: String, block: AndroidComposeUiTest<ComponentActivity>.() -> Unit) =
        runAndroidComposeUiTest<ComponentActivity> {
            setContent { ViewerTapsPreview(kinds, log) }
            waitForIdle()
            mainClock.autoAdvance = false
            block()
        }

    /** [count] taps as fast as a finger gives them, and then enough time for whatever they started. */
    private fun AndroidComposeUiTest<ComponentActivity>.tapsAt(fraction: Float, count: Int) {
        repeat(count) {
            onRoot().performTouchInput { click(Offset(width * fraction, height * 0.4f)) }
            mainClock.advanceTimeBy(120)
        }
        settle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.settle() {
        mainClock.advanceTimeBy(1_500)
        waitForIdle()
    }
}
