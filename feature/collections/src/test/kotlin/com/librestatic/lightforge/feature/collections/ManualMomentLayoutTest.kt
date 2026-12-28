package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryFoldInfo
import com.librestatic.lightforge.core.designsystem.GalleryFoldOrientation
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualMomentLayoutTest {
    private fun hinge(orientation: GalleryFoldOrientation, start: Int, end: Int) = GalleryFoldInfo(
        orientation, isSeparating = true,
        left = if (orientation == GalleryFoldOrientation.Vertical) start.dp else 0.dp,
        top = if (orientation == GalleryFoldOrientation.Horizontal) start.dp else 0.dp,
        right = if (orientation == GalleryFoldOrientation.Vertical) end.dp else 920.dp,
        bottom = if (orientation == GalleryFoldOrientation.Horizontal) end.dp else 820.dp,
    )

    @Test fun phonesUseOneColumnAndWideWindowsTwoPanes() {
        assertEquals(ManualMomentLayoutMode.Single, manualMomentLayout(412.dp, 860.dp, null).mode)
        assertEquals(ManualMomentLayoutMode.Single, manualMomentLayout(360.dp, 600.dp, null).mode)
        assertEquals(ManualMomentLayoutMode.TwoPane, manualMomentLayout(844.dp, 364.dp, null).mode)
        assertEquals(328.dp, manualMomentLayout(820.dp, 880.dp, null).leading)
        assertEquals(460.dp, manualMomentLayout(1280.dp, 760.dp, null).leading)
    }

    @Test fun aHalfFoldedDeviceKeepsTheHingeFree() {
        assertEquals(ManualMomentLayout(ManualMomentLayoutMode.Tabletop, 400.dp, 20.dp),
            manualMomentLayout(920.dp, 820.dp, hinge(GalleryFoldOrientation.Horizontal, 400, 420)))
        assertEquals(ManualMomentLayout(ManualMomentLayoutMode.TwoPane, 450.dp, 20.dp),
            manualMomentLayout(920.dp, 820.dp, hinge(GalleryFoldOrientation.Vertical, 450, 470)))
    }

    @Test fun aHingeThatLeavesNoRoomIsIgnored() {
        assertEquals(ManualMomentLayout(ManualMomentLayoutMode.TwoPane, 368.dp),
            manualMomentLayout(920.dp, 820.dp, hinge(GalleryFoldOrientation.Horizontal, 100, 120)))
    }

    @Test fun movingAPhotoTakesThePlaceOfTheTargetInBothDirections() {
        val order = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), manualMomentMoved(order, order, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), manualMomentMoved(order, order, 3, 0))
        assertEquals(order, manualMomentMoved(order, order, 1, 1))
        assertEquals(order, manualMomentMoved(order, order, 1, 9))
    }

    @Test fun photosLeftOutKeepTheirPlace() {
        val order = listOf("a", "shot", "b", "c")
        val shown = listOf("a", "b", "c")
        assertEquals(listOf("shot", "b", "a", "c"), manualMomentMoved(order, shown, 0, 1))
        assertEquals(listOf("c", "a", "shot", "b"), manualMomentMoved(order, shown, 2, 0))
    }
}
