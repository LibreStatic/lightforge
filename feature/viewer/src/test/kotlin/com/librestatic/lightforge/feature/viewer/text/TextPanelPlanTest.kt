package com.librestatic.lightforge.feature.viewer.text

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sizes are in dp with a density of 1, so the numbers read as dp. */
class TextPanelPlanTest {
    private fun layout(w: Float, h: Float, aspect: Float?) = textPanelPlan(w, h, aspect, 1f).layout

    private val wide = 16f / 9f
    private val fourThree = 4f / 3f
    private val tall = 3f / 4f
    private val veryTall = 9f / 19f

    @Test
    fun squareWindowPutsTextBelowAWidePhoto() {
        assertEquals(TextPanelLayout.Stacked, layout(700f, 700f, wide))
        assertEquals(TextPanelLayout.Stacked, layout(700f, 700f, fourThree))
    }

    @Test
    fun squareWindowPutsTextBesideATallPhoto() {
        assertEquals(TextPanelLayout.Expanded, layout(700f, 700f, tall))
        assertEquals(TextPanelLayout.Expanded, layout(700f, 700f, veryTall))
    }

    @Test
    fun aSquarePhotoInASquareWindowIsANearTieAndTakesTheSidePanel() {
        assertEquals(TextPanelLayout.Expanded, layout(700f, 700f, 1f))
    }

    @Test
    fun theRazrInnerSizeFollowsThePhotoToo() {
        assertEquals(TextPanelLayout.Stacked, layout(850f, 946f, wide))
        assertEquals(TextPanelLayout.Expanded, layout(850f, 946f, veryTall))
    }

    @Test
    fun landscapeTabletKeepsThePanelBesideBecauseThePhotoGetsMoreWidthThereThanHeightBelow() {
        assertEquals(TextPanelLayout.Expanded, layout(1280f, 800f, wide))
        assertEquals(TextPanelLayout.Expanded, layout(1280f, 800f, fourThree))
    }

    @Test
    fun portraitTabletKeepsThePanelUnderAnythingButAVeryTallPhoto() {
        assertEquals(TextPanelLayout.Stacked, layout(800f, 1280f, wide))
        assertEquals(TextPanelLayout.Stacked, layout(800f, 1280f, tall))
    }

    @Test
    fun shortUprightWindowKeepsTheBottomPanel() {
        assertEquals(TextPanelLayout.Compact, layout(360f, 400f, 0.75f))
    }

    @Test
    fun compactPhoneAndShortLandscapeAreUnchanged() {
        for (aspect in listOf(wide, fourThree, 1f, tall, veryTall, null)) {
            assertEquals(TextPanelLayout.Compact, layout(360f, 740f, aspect))
            assertEquals(TextPanelLayout.Compact, layout(411f, 900f, aspect))
            assertEquals(TextPanelLayout.Landscape, layout(800f, 360f, aspect))
            assertEquals(TextPanelLayout.Landscape, layout(900f, 400f, aspect))
        }
    }

    @Test
    fun unknownShapeKeepsTodaysChoice() {
        assertEquals(TextPanelLayout.Expanded, layout(900f, 900f, null))
        assertEquals(TextPanelLayout.Compact, layout(700f, 900f, null))
    }

    @Test
    fun theSidePanelKeepsItsMinimumAndGivesTheRestToThePhotoNeed() {
        // A wide photo needs more width than there is, so the panel falls back to its minimum.
        assertEquals(320f, sidePanelWidth(700f, 700f, wide, 320f), 0.01f)
        // A narrow photo at full height needs 700 * 9/19 = 331.6, so the text gets the rest.
        assertEquals(700f - 700f * veryTall, sidePanelWidth(700f, 700f, veryTall, 320f), 0.01f)
        // The text never takes more than 60% of the window.
        assertEquals(420f, sidePanelWidth(700f, 700f, 0.1f, 320f), 0.01f)
    }

    @Test
    fun theStackedPanelKeepsItsMinimumAndHasNoGapUnderThePhoto() {
        // 700 wide at 16:9 is 394 tall, leaving 306 for the panel.
        assertEquals(700f - 700f / wide, stackedPanelHeight(700f, 700f, 0f, wide, 300f), 0.01f)
        // A tall photo is cut to leave the minimum.
        assertEquals(300f, stackedPanelHeight(700f, 700f, 0f, tall, 300f), 0.01f)
        // The status bar is above the photo, not part of either; the photo gives way to keep the minimum.
        assertEquals(300f, stackedPanelHeight(700f, 700f, 24f, wide, 300f), 0.01f)
        assertEquals(1000f - 24f - 500f, stackedPanelHeight(1000f, 1000f, 24f, 2f, 300f), 0.01f)
    }

    @Test
    fun sizesNeverGoNegativeOrBelowTheirMinimums() {
        val windows = listOf(600f to 480f, 640f to 700f, 700f to 700f, 850f to 946f, 1280f to 800f, 800f to 1280f)
        for ((w, h) in windows) for (aspect in listOf(wide, fourThree, 1f, tall, veryTall)) {
            val plan = textPanelPlan(w, h, aspect, 1f, topInset = 24f)
            assertTrue("$w x $h $aspect: $plan", plan.panelSize >= 0f)
            val frame = photoFrameFor(plan, w, h, 24f)
            if (frame != null) {
                assertTrue("$w x $h $aspect: $frame", frame.width >= 0f && frame.height >= 0f)
            }
            when (plan.layout) {
                TextPanelLayout.Expanded -> assertTrue("$w x $h $aspect: $plan", plan.panelSize >= 320f)
                TextPanelLayout.Stacked -> assertTrue("$w x $h $aspect: $plan", plan.panelSize >= 360f)
                else -> Unit
            }
        }
    }

    @Test
    fun theChosenArrangementNeverLeavesLessPhotoThanTheOtherByMoreThanTheTie() {
        val windows = listOf(640f to 700f, 700f to 700f, 850f to 946f, 1280f to 800f, 800f to 1280f)
        for ((w, h) in windows) for (aspect in listOf(wide, fourThree, 1f, tall, veryTall)) {
            val plan = textPanelPlan(w, h, aspect, 1f)
            val side = fittedArea(w - sidePanelWidth(w, h, aspect, 320f), h, aspect)
            val stacked = fittedArea(w, h - stackedPanelHeight(w, h, 0f, aspect, 360f), aspect)
            when (plan.layout) {
                TextPanelLayout.Expanded -> assertTrue("$w x $h $aspect", side >= stacked * 0.9f - 0.01f)
                TextPanelLayout.Stacked -> assertTrue("$w x $h $aspect", stacked > side / 0.9f * 0.9f - 0.01f)
                else -> Unit
            }
        }
    }

    @Test
    fun theStackedPhotoFrameSitsBelowTheStatusBarAndAbutsThePanel() {
        val plan = textPanelPlan(700f, 700f, wide, 1f, topInset = 24f)
        val frame = photoFrameFor(plan, 700f, 700f, 24f)!!
        assertEquals(24f, frame.top, 0.01f)
        assertEquals(700f - plan.panelSize, frame.bottom, 0.01f)
        assertEquals(700f, frame.width, 0.01f)
    }

    @Test
    fun theCompactPanelHeightIsMonotonicAndNeverAboveItsOpenTop() {
        var previous = -1f
        for (step in 0..20) {
            val f = step / 20f
            val m = compactPanelMetrics(2000f, 100f, 150f, 0f, 150f, 48f, f, 1f - f)
            assertTrue("panel grows with the fraction", m.panel >= previous)
            assertTrue("panel is never taller than its open height", m.panel <= 1400f + 0.01f)
            assertTrue("list is never negative", m.list >= 0f)
            assertTrue("the parts always fit in the panel", 48f + 100f + m.strip + 0f + 150f + m.list <= m.panel + 0.01f)
            previous = m.panel
        }
    }

    @Test
    fun theCompactPanelWithoutTheListIsExactlyItsClosedHeight() {
        val m = compactPanelMetrics(2000f, 100f, 150f, 20f, 150f, 48f, 0f, 1f)
        assertEquals(468f, m.panel, 0.01f)
        assertEquals(0f, m.list, 0.01f)
        assertEquals(468f, m.collapsed, 0.01f)
    }

    @Test
    fun aFoldedStripFeedsTheList() {
        val closed = compactPanelMetrics(2000f, 100f, 150f, 0f, 150f, 48f, 1f, 0f)
        val withStrip = compactPanelMetrics(2000f, 100f, 150f, 0f, 150f, 48f, 1f, 1f)
        assertEquals(withStrip.list + 150f, closed.list, 0.01f)
        assertEquals(closed.panel, withStrip.panel, 0.01f)
    }

    @Test
    fun aDocumentStartsUnderTheBackButton() {
        // A page as wide as a phone: fitted in the frame above the panel it would begin behind the button.
        val frame = compactPhotoFrame(400f, 800f, 200f)
        val clear = photoFrameClearOfBack(frame, 0.707f, windowWidth = 400f, buttonWidth = 56f, buttonBottom = 80f)

        assertEquals(80f, clear.top, 0f)
        assertEquals(frame.bottom, clear.bottom, 0f)
    }

    @Test
    fun aPhotoThatStaysClearOfTheBackButtonKeepsItsFrame() {
        val frame = compactPhotoFrame(400f, 800f, 200f)

        // Wide: it sits lower than the button. Narrow: it stands beside it.
        assertEquals(frame, photoFrameClearOfBack(frame, 1.6f, 400f, 56f, 80f))
        assertEquals(frame, photoFrameClearOfBack(frame, 0.4f, 400f, 56f, 80f))
        assertEquals(frame, photoFrameClearOfBack(frame, 0.4f, 400f, 56f, 80f, rightToLeft = true))
        assertEquals(frame, photoFrameClearOfBack(frame, null, 400f, 56f, 80f))
    }

    @Test
    fun sidePanelLayoutsKeepThePhotoOnTheOtherSideInRightToLeft() {
        listOf(TextPanelLayout.Landscape, TextPanelLayout.Expanded).forEach { layout ->
            val plan = TextPanelPlan(layout, 400f)
            val leftToRight = photoFrameFor(plan, 1000f, 600f, 24f)!!
            val rightToLeft = photoFrameFor(plan, 1000f, 600f, 24f, rightToLeft = true)!!
            assertEquals(0f, leftToRight.left, 0.01f)
            assertEquals(600f, leftToRight.right, 0.01f)
            assertEquals(400f, rightToLeft.left, 0.01f)
            assertEquals(1000f, rightToLeft.right, 0.01f)
        }
    }

    @Test
    fun actionsTakeTwoRowsWhenCopyWouldHaveNoRoom() {
        assertFalse(actionsFitOneRow(130.dp, 3))
        assertFalse(actionsFitOneRow(130.dp, 2))
        assertTrue(actionsFitOneRow(328.dp, 3))
    }
}
