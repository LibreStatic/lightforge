package com.librestatic.lightforge.core.search

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class SearchHemisphereTest {
    @Test
    fun regionsMapToTheirHemisphere() {
        assertEquals(Hemisphere.South, hemisphereForRegion("AR"))
        assertEquals(Hemisphere.South, hemisphereForRegion("au"))
        assertEquals(Hemisphere.North, hemisphereForRegion("ES"))
        assertEquals(Hemisphere.North, hemisphereForRegion("US"))
        assertNull(hemisphereForRegion(""))
        assertNull(hemisphereForRegion(null))
    }

    @Test
    fun photoLatitudesDecideByWeight() {
        assertEquals(Hemisphere.South, hemisphereFromPhotoLatitudes(listOf(-34.6 to 600L, 41.9 to 130L)))
        assertEquals(Hemisphere.North, hemisphereFromPhotoLatitudes(listOf(-34.6 to 10L, 41.9 to 130L)))
        assertNull(hemisphereFromPhotoLatitudes(emptyList()))
    }
}
