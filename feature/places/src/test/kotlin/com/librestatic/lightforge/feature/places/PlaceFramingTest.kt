package com.librestatic.lightforge.feature.places

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class PlaceFramingTest {
    @Test
    fun noPointsMeansNoCamera() {
        assertNull(framePins(emptyList(), PlaceBounds.World, 0.0, 5.0))
    }

    @Test
    fun singlePinGetsCityZoomClampedToThePack() {
        val city = framePins(listOf(-34.6 to -58.38), PlaceBounds.World, 0.0, 14.0)
        assertNotNull(city)
        city!!
        assertEquals(10.0, city.zoom, 1e-9)
        assertEquals(-34.6, city.latitude, 1e-9)
        assertEquals(5.0, framePins(listOf(-34.6 to -58.38), PlaceBounds.World, 0.0, 5.0)!!.zoom, 1e-9)
    }

    @Test
    fun pinsAllOverTheWorldShowThePartWithMostOfThem() {
        val argentina = List(80) { -34.6 - it * 0.01 to -58.4 - it * 0.02 }
        val far = listOf(35.68 to 139.69, -33.87 to 151.2, 48.85 to 2.35, 71.0 to 25.8, 40.7 to -74.0)
        val camera = framePins(argentina + far, PlaceBounds.World, 0.5, 14.0)!!
        // At this zoom the window is about 179 degrees wide and 74 high.
        assertTrue("$camera", argentina.all { (lat, lon) ->
            kotlin.math.abs(lat - camera.latitude) < 37 && kotlin.math.abs(lon - camera.longitude) < 89 })
    }

    @Test
    fun spreadPinsFitAndCenter() {
        val camera = framePins(listOf(35.68 to 139.69, -34.6 to -58.38), PlaceBounds.World, 0.0, 5.0)
        assertNotNull(camera)
        camera!!
        assertEquals(0.0, camera.zoom, 1e-9)
        assertEquals((35.68 - 34.6) / 2, camera.latitude, 1e-9)
        val near = framePins(listOf(48.8 to 2.3, 51.5 to -0.12), PlaceBounds.World, 0.0, 14.0)
        assertNotNull(near)
        near!!
        assertTrue("zoom ${near.zoom}", near.zoom in 4.0..7.0)
    }
}
