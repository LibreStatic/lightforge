package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerColorModeOwnershipTest {
    private class FakeWindow : ColorModeWindow {
        override var colorMode = Default
        var headroomClears = 0

        override fun clearHdrHeadroom() {
            headroomClears++
        }
    }

    private val ownership = ViewerColorModeOwnership { if (it == ViewerColorMode.Hdr) Hdr else Wide }
    private val window = FakeWindow()

    private fun claim(target: ColorModeWindow = window, priority: Int = 0) =
        ViewerColorModeOwnership.Claim(target, priority) {}

    @Test
    fun sdrSlideDropsTheCoveredViewersHdrAndTheViewerGetsItBack() {
        val viewer = claim()
        val slideshow = claim(priority = 1)
        ownership.add(viewer, ViewerColorMode.Hdr)
        ownership.add(slideshow, ViewerColorMode.None)
        assertEquals(Wide, window.colorMode)
        assertEquals(1, window.headroomClears)
        assertFalse(viewer.isOwner)

        ownership.remove(slideshow)
        assertEquals(Hdr, window.colorMode)
        assertTrue(viewer.isOwner)

        ownership.remove(viewer)
        assertEquals(Default, window.colorMode)
        assertTrue(ownership.isEmpty)
    }

    @Test
    fun aViewerArrivingOrChangingUnderTheSlideshowDoesNotTakeTheWindow() {
        val slideshow = claim(priority = 1)
        val viewer = claim()
        ownership.add(slideshow, ViewerColorMode.Hdr)
        ownership.add(viewer, ViewerColorMode.WideColorGamut)
        ownership.update(viewer, ViewerColorMode.None)
        assertTrue(slideshow.isOwner)
        assertEquals(Hdr, window.colorMode)
    }

    @Test
    fun overlayInAnotherWindowPutsTheViewerWindowBack() {
        val dialog = FakeWindow()
        val viewer = claim(dialog)
        val slideshow = claim(priority = 1)
        ownership.add(viewer, ViewerColorMode.Hdr)
        assertEquals(Hdr, dialog.colorMode)
        assertEquals(Default, window.colorMode)

        ownership.add(slideshow, ViewerColorMode.Hdr)
        assertEquals(Default, dialog.colorMode)
        assertEquals(Hdr, window.colorMode)

        ownership.remove(slideshow)
        assertEquals(Hdr, dialog.colorMode)
        assertEquals(Default, window.colorMode)
    }

    @Test
    fun anSdrSlideshowOnItsOwnLeavesTheWindowAlone() {
        window.colorMode = Untouched
        val slideshow = claim(priority = 1)
        ownership.add(slideshow, ViewerColorMode.None)
        ownership.remove(slideshow)
        assertEquals(Untouched, window.colorMode)
    }

    private companion object {
        const val Default = 0
        const val Wide = 1
        const val Hdr = 2
        const val Untouched = 7
    }
}
