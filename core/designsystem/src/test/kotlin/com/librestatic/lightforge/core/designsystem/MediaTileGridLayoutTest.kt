package com.librestatic.lightforge.core.designsystem

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.preferences.ThumbnailSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTileGridLayoutTest {
    private val gutter = 20.dp

    @Test
    fun simpleGridsUseTheSameGeometryAsPhotos() {
        listOf(360, 412, 700, 1280).forEach { width ->
            val photos = mediaGridLayout(width.dp)
            // One item or a hundred: the tiles keep the size they have in Photos.
            listOf(null, 1, 2, 100).forEach { count ->
                assertEquals(photos, mediaTileGridLayout(width.dp, ThumbnailTileSettings(), itemCount = count))
            }
        }
    }

    @Test
    fun simpleGridsFollowTheChosenColumns() {
        assertEquals(5, mediaTileGridLayout(412.dp, ThumbnailTileSettings(preferredColumns = 5)).columns)
        assertEquals(2, mediaTileGridLayout(412.dp, ThumbnailTileSettings(preferredColumns = 2), itemCount = 1).columns)
    }

    @Test
    fun detailedGridsKeepRoomForTextWhateverTheChosenColumns() {
        val details = ThumbnailTileSettings(showDetails = true)
        val dense = mediaTileGridLayout(412.dp, details.copy(preferredColumns = 6), itemCount = 100, detailsGutter = gutter)
        assertEquals(mediaTileGridLayout(412.dp, details, itemCount = 100, detailsGutter = gutter), dense)
        assertTrue(dense.cellSize >= 100.dp)
        assertEquals(gutter, dense.startPadding)
    }

    @Test
    fun storedSettingsReachTheTiles() {
        val defaults = ThumbnailSettings().tileSettings()
        assertFalse(defaults.showDetails)
        assertNull(defaults.preferredColumns)
        val changed = ThumbnailSettings(cropToFill = false, gridColumns = 4, showTileDetails = true).tileSettings()
        assertTrue(changed.showDetails)
        assertEquals(4, changed.preferredColumns)
        assertFalse(changed.cropToFill)
    }
}
