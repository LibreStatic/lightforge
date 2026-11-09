package com.librestatic.lightforge.core.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GallerySettingsTest {
    @Test fun `legacy seek bar is the default video scrubbing mode`() {
        assertEquals(VideoScrubbingMode.LegacySeekBar, GallerySettings().playback.videoScrubbingMode)
        assertEquals(FrameInterpolationEngine.Automatic, GallerySettings().playback.frameInterpolationEngine)
        assertEquals(20, GallerySettings().analysis.fullAnalysisMinimumBatteryPercent)
        assertEquals(5, GallerySettings.CurrentSchemaVersion)
    }

    @Test fun `video playback speed defaults to normal and is one of the offered speeds`() {
        assertEquals(1f, GallerySettings().playback.videoPlaybackSpeed)
        assertEquals(listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f), PlaybackSettings.PlaybackSpeeds)
    }

    @Test fun `video gesture defaults`() {
        val g = GestureSettings()
        assertEquals(VideoHoldAction.FastRewind, g.videoHoldLeft)
        assertEquals(VideoHoldAction.SlowMotion, g.videoHoldCenter)
        assertEquals(VideoHoldAction.FastForward, g.videoHoldRight)
        assertEquals(2f, g.videoFastSpeed)
        assertEquals(listOf(1.5f, 2f, 3f, 4f), GestureSettings.VideoFastSpeeds)
        assertEquals(SlowMotionDragMode.Shuttle, g.slowMotionDragMode)
        assertTrue(g.videoFastForwardAudio)
        assertTrue(g.videoHoldLiveSpeed)
        assertEquals(VideoDoubleTapAction.SeekBack, g.videoDoubleTapLeft)
        assertEquals(VideoDoubleTapAction.Zoom, g.videoDoubleTapCenter)
        assertEquals(VideoDoubleTapAction.SeekForward, g.videoDoubleTapRight)
        assertTrue(g.videoTwoFingerPlayPause)
    }

    @Test fun `exact bucket overrides the deepest inherited path`() {
        val rules = mapOf(
            FolderSelectionTarget.Path("external_primary", "Pictures/") to false,
            FolderSelectionTarget.Path("external_primary", "Pictures/Family/") to true,
            FolderSelectionTarget.Bucket("external_primary", 7L) to false,
        )

        assertTrue(FolderSelectionPolicy.isSelected(true, rules, "external_primary", 6L, "Pictures/Family/Trip/"))
        assertFalse(FolderSelectionPolicy.isSelected(true, rules, "external_primary", 7L, "Pictures/Family/"))
        assertFalse(FolderSelectionPolicy.isSelected(true, rules, "external_primary", 8L, "Pictures/Other/"))
        assertTrue(FolderSelectionPolicy.isSelected(true, rules, "sd-card", 8L, "Pictures/Other/"))
    }

    @Test fun `relative paths are canonicalized`() {
        assertEquals("Pictures/Family/", FolderSelectionPolicy.normalizeRelativePath("/Pictures//Family\\"))
        assertEquals(null, FolderSelectionPolicy.normalizeRelativePath("///"))
    }

    @Test fun `legacy bucket sets migrate without changing the active mode`() {
        val token = GalleryFolderToken.encode("external_primary", 42L)
        val excludedMode = migrateLegacyFolderRules(
            FolderSelectionMode.AllExceptExcluded,
            included = setOf(token),
            excluded = setOf(token),
        )
        val includedMode = migrateLegacyFolderRules(
            FolderSelectionMode.OnlyIncluded,
            included = setOf(token),
            excluded = setOf(token),
        )

        val target = FolderSelectionTarget.Bucket("external_primary", 42L)
        assertFalse(excludedMode.getValue(target))
        assertTrue(includedMode.getValue(target))
    }

    @Test
    fun `type filter toggles as a set and returns to All when emptied`() {
        val both = LibrarySettings().withFilterToggled(LibraryFilter.Images).withFilterToggled(LibraryFilter.Videos)
        assertEquals(setOf(LibraryFilter.Images, LibraryFilter.Videos), both.activeFilters())
        assertEquals(LibraryFilter.Images, both.filter)
        val videosOnly = both.withFilterToggled(LibraryFilter.Images)
        assertEquals(setOf(LibraryFilter.Videos), videosOnly.activeFilters())
        assertEquals(LibraryFilter.Videos, videosOnly.filter)
        assertEquals(LibraryFilter.All, videosOnly.withFilterToggled(LibraryFilter.Videos).filter)
        assertEquals(LibrarySettings(), both.withFilterToggled(LibraryFilter.All))
    }
}
