package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaGridSectionsTest {
    @Test
    fun aSectionInsideAPageUsesTheGapOfPhotosAndNoMarginOfItsOwn() {
        listOf(328, 380, 688, 1168).forEach { width ->
            val section = mediaTileSectionLayout(width.dp, (width + 32).dp, ThumbnailTileSettings())
            assertEquals(GalleryGridMetrics.Gap, section.gap)
            assertEquals(0.dp, section.startPadding)
            assertTrue(section.columns >= AdaptiveMediaGridDefaults.MinColumns)
        }
    }

    @Test
    fun aSectionHasTheColumnsOfPhotosOnTheSamePage() {
        for (page in 320..1280) {
            val settings = ThumbnailTileSettings()
            val section = mediaTileSectionLayout((page - 32).dp, page.dp, settings)
            assertEquals("page $page", mediaTileGridLayout(page.dp, settings).columns, section.columns)
            assertEquals((page - 32).toFloat(), section.contentWidth.value, 0.01f)
        }
        assertEquals(3, mediaTileSectionLayout(328.dp, 360.dp, ThumbnailTileSettings()).columns)
    }

    @Test
    fun aSectionFollowsTheChosenColumns() {
        assertEquals(5, mediaTileSectionLayout(380.dp, 412.dp, ThumbnailTileSettings(preferredColumns = 5)).columns)
    }

    @Test
    fun aDetailedSectionHasNoMarginOfItsOwnEither() {
        assertEquals(0.dp, mediaTileSectionLayout(380.dp, 412.dp, ThumbnailTileSettings(showDetails = true), details = true).startPadding)
    }

    @Test
    fun headersKeepThePageMarginWhateverTheGridUses() {
        listOf(ThumbnailTileSettings(), ThumbnailTileSettings(showDetails = true)).forEach { settings ->
            val layout = mediaTileGridLayout(412.dp, settings)
            assertTrue(layout.startPadding + layout.headerInset >= GallerySpacing.Lg)
        }
    }
}
