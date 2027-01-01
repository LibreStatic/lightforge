package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class MediaEditorLayoutTest {
    private fun mode(width: Dp, height: Dp, previous: MediaEditorLayoutMode? = null) =
        mediaEditorLayout(width, height, previous = previous).mode

    @Test
    fun phonesStackInPortraitAndSplitInLandscape() {
        assertEquals(MediaEditorLayoutMode.Stacked, mode(393.dp, 852.dp))
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(852.dp, 393.dp))
        // A small phone on its side still fits 440 dp of media beside a 300 dp inspector.
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(780.dp, 360.dp))
        assertEquals(MediaEditorLayoutMode.Stacked, mode(720.dp, 420.dp))
    }

    @Test
    fun squareFoldableGetsTheSameLayoutEitherWayRound() {
        val portrait = mediaEditorLayout(852.dp, 883.dp)
        val landscape = mediaEditorLayout(883.dp, 852.dp)
        assertEquals(MediaEditorLayoutMode.TwoPane, portrait.mode)
        assertEquals(MediaEditorLayoutMode.TwoPane, landscape.mode)
        assertEquals(360.dp, portrait.inspectorWidth)
        assertEquals(360.dp, landscape.inspectorWidth)
    }

    @Test
    fun tallWindowsStackEvenWhenWide() {
        assertEquals(MediaEditorLayoutMode.Stacked, mode(800.dp, 1280.dp))
    }

    @Test
    fun breakpointHasHysteresis() {
        assertEquals(MediaEditorLayoutMode.Stacked, mode(790.dp, 760.dp))
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(800.dp, 760.dp))
        // Shrinking a two-pane window keeps it until it drops below 776 dp.
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(780.dp, 760.dp, MediaEditorLayoutMode.TwoPane))
        assertEquals(MediaEditorLayoutMode.Stacked, mode(775.dp, 760.dp, MediaEditorLayoutMode.TwoPane))
        assertEquals(MediaEditorLayoutMode.Stacked, mode(780.dp, 760.dp, MediaEditorLayoutMode.Stacked))
    }

    @Test
    fun inspectorStaysBetween360And440AndLeavesTheMediaRoom() {
        listOf(852.dp to 393.dp, 1280.dp to 800.dp, 1920.dp to 1080.dp, 883.dp to 852.dp).forEach { (w, h) ->
            val layout = mediaEditorLayout(w, h)
            assertTrue("$w x $h", layout.inspectorWidth in 360.dp..440.dp)
            assertTrue("$w x $h", w - layout.inspectorWidth >= MediaEditorLayoutTokens.MinMediaWidth)
        }
        assertEquals(440.dp, mediaEditorLayout(1920.dp, 1080.dp).inspectorWidth)
        // Below 800 dp the inspector shrinks toward 300 dp before the media drops under 440 dp.
        val short = mediaEditorLayout(760.dp, 360.dp)
        assertEquals(320.dp, short.inspectorWidth)
        assertEquals(300.dp, mediaEditorLayout(740.dp, 360.dp).inspectorWidth)
    }

    @Test
    fun separatingHingesSplitTheEditorAroundTheHinge() {
        val book = mediaEditorLayout(
            900.dp, 1_000.dp,
            GalleryFoldInfo(GalleryFoldOrientation.Vertical, true, 440.dp, 0.dp, 460.dp, 1_000.dp),
        )
        assertEquals(MediaEditorLayoutMode.Book, book.mode)
        assertEquals(440.dp, book.hingeStart)
        assertEquals(460.dp, book.hingeEnd)
        val tabletop = mediaEditorLayout(
            900.dp, 1_000.dp,
            GalleryFoldInfo(GalleryFoldOrientation.Horizontal, true, 0.dp, 500.dp, 900.dp, 520.dp),
        )
        assertEquals(MediaEditorLayoutMode.Tabletop, tabletop.mode)
        // A pane narrower than 320 dp cannot hold a region: fall back to the size rules.
        val lopsided = mediaEditorLayout(
            900.dp, 1_000.dp,
            GalleryFoldInfo(GalleryFoldOrientation.Vertical, true, 200.dp, 0.dp, 220.dp, 1_000.dp),
        )
        assertEquals(MediaEditorLayoutMode.TwoPane, lopsided.mode)
        // A flat (non-separating) fold changes nothing.
        val flat = mediaEditorLayout(
            852.dp, 883.dp,
            GalleryFoldInfo(GalleryFoldOrientation.Vertical, false, 426.dp, 0.dp, 426.dp, 883.dp),
        )
        assertEquals(MediaEditorLayoutMode.TwoPane, flat.mode)
    }

    @Test
    fun foldMovesIntoBodyCoordinates() {
        val fold = GalleryFoldInfo(GalleryFoldOrientation.Horizontal, true, 0.dp, 500.dp, 900.dp, 520.dp)
        val local = fold.toLocal(0.dp, 64.dp, 900.dp, 900.dp)
        assertEquals(436.dp, local.top)
        assertEquals(456.dp, local.bottom)
    }

    @Test
    fun wideMediaStacksInSquareWindowsOnly() {
        fun mode(width: Dp, height: Dp, aspect: Float?) = mediaEditorLayout(width, height, mediaAspect = aspect).mode
        // Unfolded foldable: 16:9 video is far larger across the full width than beside the inspector.
        assertEquals(MediaEditorLayoutMode.Stacked, mode(852.dp, 883.dp, 16f / 9f))
        assertEquals(MediaEditorLayoutMode.Stacked, mode(883.dp, 852.dp, 16f / 9f))
        // Square, portrait or unknown media keep the side-by-side inspector.
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(883.dp, 852.dp, 1f))
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(883.dp, 852.dp, 9f / 16f))
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(883.dp, 852.dp, null))
        // Landscape windows already give the media pane its full height.
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(1280.dp, 800.dp, 16f / 9f))
        assertEquals(MediaEditorLayoutMode.TwoPane, mode(852.dp, 393.dp, 16f / 9f))
    }

    @Test
    fun stackedBodyFitsWideMediaToItsWidth() {
        assertEquals(0.4f, initialStackedMediaFraction(720.dp, 1000.dp, 1.8f, fallback = 0.35f), 0.001f)
        // Capped so the controls keep room, and the fallback applies while the aspect is unknown.
        assertEquals(0.5f, initialStackedMediaFraction(900.dp, 600.dp, 1.5f, fallback = 0.35f), 0.001f)
        assertEquals(0.35f, initialStackedMediaFraction(900.dp, 600.dp, null, fallback = 0.35f), 0.001f)
    }

    @Test
    fun arrangementsApplyOnlyToPortraitStackedBodies() {
        val stacked = MediaEditorLayoutMode.Stacked
        assertEquals(
            listOf(MediaEditorArrangement.Stacked, MediaEditorArrangement.StackedTall, MediaEditorArrangement.Beside),
            mediaEditorArrangements(412.dp, 803.dp, stacked),
        )
        assertEquals(
            listOf(MediaEditorArrangement.Stacked, MediaEditorArrangement.StackedTall),
            mediaEditorArrangements(359.dp, 800.dp, stacked),
        )
        assertTrue(mediaEditorArrangements(360.dp, 800.dp, stacked).contains(MediaEditorArrangement.Beside))
        // Landscape stacked bodies keep the resize handle; other modes have no choice.
        assertTrue(mediaEditorArrangements(700.dp, 400.dp, stacked).isEmpty())
        assertTrue(mediaEditorArrangements(400.dp, 400.dp, stacked).isEmpty())
        assertTrue(mediaEditorArrangements(412.dp, 803.dp, MediaEditorLayoutMode.TwoPane).isEmpty())
        assertTrue(mediaEditorArrangements(412.dp, 803.dp, MediaEditorLayoutMode.Book).isEmpty())
        assertTrue(mediaEditorArrangements(412.dp, 803.dp, MediaEditorLayoutMode.Tabletop).isEmpty())
    }

    @Test
    fun preferredArrangementFollowsTheMediaShape() {
        assertEquals(MediaEditorArrangement.Stacked, preferredMediaEditorArrangement(null))
        assertEquals(MediaEditorArrangement.StackedTall, preferredMediaEditorArrangement(9f / 21f))
        assertEquals(MediaEditorArrangement.StackedTall, preferredMediaEditorArrangement(0.5f))
        assertEquals(MediaEditorArrangement.StackedTall, preferredMediaEditorArrangement(9f / 16f))
        assertEquals(MediaEditorArrangement.StackedTall, preferredMediaEditorArrangement(0.79f))
        assertEquals(MediaEditorArrangement.Stacked, preferredMediaEditorArrangement(0.8f))
        assertEquals(MediaEditorArrangement.Stacked, preferredMediaEditorArrangement(16f / 9f))
    }

    @Test
    fun resolvedArrangementFallsBackToTheFirstAvailablePreferred() {
        val all = listOf(MediaEditorArrangement.Stacked, MediaEditorArrangement.StackedTall, MediaEditorArrangement.Beside)
        val narrow = all.dropLast(1)
        assertEquals(MediaEditorArrangement.Beside, resolveMediaEditorArrangement(MediaEditorArrangement.Beside, all))
        assertEquals(MediaEditorArrangement.StackedTall, resolveMediaEditorArrangement(MediaEditorArrangement.Beside, narrow))
        assertEquals(MediaEditorArrangement.Stacked, resolveMediaEditorArrangement(null, listOf(MediaEditorArrangement.Stacked)))
        assertEquals(null, resolveMediaEditorArrangement(MediaEditorArrangement.Beside, emptyList()))
    }

    @Test
    fun nextArrangementCyclesAndWraps() {
        val all = listOf(MediaEditorArrangement.Stacked, MediaEditorArrangement.StackedTall, MediaEditorArrangement.Beside)
        assertEquals(MediaEditorArrangement.StackedTall, nextMediaEditorArrangement(MediaEditorArrangement.Stacked, all))
        assertEquals(MediaEditorArrangement.Stacked, nextMediaEditorArrangement(MediaEditorArrangement.Beside, all))
        assertEquals(MediaEditorArrangement.Stacked, nextMediaEditorArrangement(null, all))
        assertEquals(null, nextMediaEditorArrangement(MediaEditorArrangement.Stacked, emptyList()))
    }

    @Test
    fun aspectBucketsSplitAtTheDocumentedThresholds() {
        assertEquals("unknown", mediaAspectBucket(null))
        assertEquals("ultra_tall", mediaAspectBucket(9f / 21f))
        assertEquals("ultra_tall", mediaAspectBucket(0.5f))
        assertEquals("tall", mediaAspectBucket(9f / 16f))
        assertEquals("tall", mediaAspectBucket(0.79f))
        assertEquals("square", mediaAspectBucket(0.8f))
        assertEquals("square", mediaAspectBucket(1.25f))
        assertEquals("wide", mediaAspectBucket(16f / 9f))
        assertEquals("wide", mediaAspectBucket(2f))
        assertEquals("ultra_wide", mediaAspectBucket(21f / 9f))
    }

    @Test
    fun toolsMoveToTheBottomBarOnlyBeside() {
        assertTrue(MediaEditorLayout(MediaEditorLayoutMode.Stacked, arrangement = MediaEditorArrangement.Beside).toolsInBottomBar)
        assertTrue(!MediaEditorLayout(MediaEditorLayoutMode.Stacked, arrangement = MediaEditorArrangement.StackedTall).toolsInBottomBar)
        assertTrue(!MediaEditorLayout(MediaEditorLayoutMode.Stacked, arrangement = MediaEditorArrangement.Beside).isSideBySide)
        assertTrue(!MediaEditorLayout(MediaEditorLayoutMode.Stacked).toolsInBottomBar)
    }

    @Test
    fun stackedSplitRangeIsTheFixedFractionBand() {
        val range = mediaEditorSplitRange(MediaEditorArrangement.StackedTall, 393.dp, 852.dp)
        assertEquals(0.2f, range.start, 0.0001f)
        assertEquals(0.7f, range.endInclusive, 0.0001f)
    }

    @Test
    fun besideSplitRangeKeepsBothPanesUsable() {
        // 412 dp: 388 dp to split; 140 dp media at least, 200 dp controls at least.
        val wide = mediaEditorSplitRange(MediaEditorArrangement.Beside, 412.dp, 892.dp)
        assertEquals(140f / 388f, wide.start, 0.0001f)
        assertEquals(1f - 200f / 388f, wide.endInclusive, 0.0001f)
        // 360 dp: 336 dp to split, the two minimums do not fit, so the range collapses to its lower bound.
        val narrow = mediaEditorSplitRange(MediaEditorArrangement.Beside, 360.dp, 780.dp)
        assertEquals(140f / 336f, narrow.start, 0.0001f)
        assertEquals(narrow.start, narrow.endInclusive, 0f)
    }

    @Test
    fun defaultSplitFractionIsClampedIntoTheRange() {
        assertEquals(0.4f, defaultMediaEditorSplitFraction(MediaEditorArrangement.Beside, 412.dp, 892.dp), 0.0001f)
        assertEquals(140f / 336f, defaultMediaEditorSplitFraction(MediaEditorArrangement.Beside, 360.dp, 780.dp), 0.0001f)
        assertEquals(
            0.5f,
            defaultMediaEditorSplitFraction(MediaEditorArrangement.Stacked, 393.dp, 852.dp, 1f, 1f),
            0.0001f,
        )
        assertEquals(
            0.7f,
            defaultMediaEditorSplitFraction(MediaEditorArrangement.StackedTall, 393.dp, 852.dp, 9f, 1f),
            0.0001f,
        )
    }

    @Test
    fun horizontalMediaLeavesItsEmptyBandsToTheControls() {
        // 16:9 in a phone held upright: the preview is exactly as tall as the photo.
        val wide = requireNotNull(stackedFitFraction(411.dp, 780.dp, 16f / 9, preset = 0.4f))
        assertEquals(411f * 9 / 16, wide * (780f - 24f), 0.5f)
        // Upright and square photos, and unknown ones, keep the usual share.
        assertNull(stackedFitFraction(411.dp, 780.dp, 0.75f, preset = 0.4f))
        assertNull(stackedFitFraction(411.dp, 780.dp, 1f, preset = 0.4f))
        assertNull(stackedFitFraction(411.dp, 780.dp, null, preset = 0.4f))
        // Never more than the usual share.
        assertNull(stackedFitFraction(600.dp, 700.dp, 1.4f, preset = 0.4f))
        // A 3:1 panorama is hugged as well, although it needs less than people can usually drag the preview to...
        val panorama = requireNotNull(stackedFitFraction(411.dp, 780.dp, 3f, preset = 0.4f))
        assertEquals(411f / 3, panorama * (780f - 24f), 0.5f)
        assertTrue(panorama < MediaEditorLayoutTokens.StackedMediaFractionMin)
        // ...but an extreme one keeps the height the buttons over the preview need.
        val extreme = requireNotNull(stackedFitFraction(411.dp, 780.dp, 6f, preset = 0.4f))
        assertEquals(MediaEditorLayoutTokens.StackedFitMinHeight.value, extreme * (780f - 24f), 0.5f)
    }
}
