package com.librestatic.lightforge.feature.places

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesMapCameraTest {
    private val pack =
        OfflineMapPackage(
            id = "pack",
            name = "Region",
            fileName = "pack.pmtiles",
            format = OfflineMapFormat.PMTilesVector,
            bytes = 1L,
            sha256 = "0".repeat(64),
            bounds = PlaceBounds(-10.0, -5.0, 10.0, 5.0),
            minZoom = 4,
            maxZoom = 14,
            schema = "protomaps-v4",
            attribution = "",
            installedAt = 0L,
            source = "local",
        )

    @Test
    fun focusCameraIsLimitedToThePackZoomRange() {
        val high = focusCamera(pack, OfflineMapCamera(1.0, 2.0, 18.0))
        assertEquals(1.0, high.latitude, 0.0)
        assertEquals(2.0, high.longitude, 0.0)
        assertEquals(14.0, high.zoom, 0.0)

        val low = focusCamera(pack, OfflineMapCamera(1.0, 2.0, 1.0))
        assertEquals(4.0, low.zoom, 0.0)

        val inside = focusCamera(pack, OfflineMapCamera(1.0, 2.0, 9.5))
        assertEquals(9.5, inside.zoom, 0.0)
    }

    @Test
    fun pendingFocusIsPassedWhenTheMapIsCreated() {
        val focus = OfflineMapCamera(3.0, 4.0, 20.0)
        val previous = OfflineMapCamera(-9.0, -8.0, 6.0)
        val creation =
            mapCameraForCreation(pack, focus, appliedFocus = null, camera = previous)
        assertEquals(OfflineMapCamera(3.0, 4.0, 14.0), creation)
    }

    @Test
    fun movementAfterFocusIsPreservedOnLaterMapCreation() {
        val focus = OfflineMapCamera(3.0, 4.0, 12.0)
        val moved = OfflineMapCamera(5.0, 6.0, 8.0)
        val creation =
            mapCameraForCreation(pack, focus, appliedFocus = focus, camera = moved)
        assertEquals(moved, creation)
    }

    @Test
    fun restorationWithoutFocusKeepsTheSavedCamera() {
        val restored = OfflineMapCamera(5.0, 6.0, 8.0)
        val creation =
            mapCameraForCreation(pack, focus = null, appliedFocus = null, camera = restored)
        assertEquals(restored, creation)
    }

    @Test
    fun packCenterMatchesBoundsCenterAndDefaultZoom() {
        val centered = packCenterCamera(pack)
        assertEquals(0.0, centered.latitude, 0.0)
        assertEquals(0.0, centered.longitude, 0.0)
        assertEquals(10.0, centered.zoom, 0.0)

        val dense = pack.copy(minZoom = 12, maxZoom = 14)
        assertEquals(12.0, packCenterCamera(dense).zoom, 0.0)
    }
}
