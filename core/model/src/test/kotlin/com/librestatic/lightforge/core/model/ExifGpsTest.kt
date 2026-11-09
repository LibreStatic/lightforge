package com.librestatic.lightforge.core.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ExifGpsTest {
    private fun exif(lat: Double, lon: Double) = ExifGps.toExif(GeoCoordinate(lat, lon))

    @Test fun northEast() {
        val v = exif(40.5, 3.25)
        assertEquals(ExifGpsValue("40/1,30/1,0/1000", "N", "3/1,15/1,0/1000", "E"), v)
    }

    @Test fun southWest() {
        val v = exif(-33.8688, -151.2093)
        assertEquals("S", v.latitudeRef)
        assertEquals("W", v.longitudeRef)
        assertEquals("33/1,52/1,7680/1000", v.latitude)
        assertEquals("151/1,12/1,33480/1000", v.longitude)
    }

    @Test fun secondsRoundingCarriesIntoMinutes() {
        // 10 deg 29' 59.9996" rounds to 60.000" and must become 10 deg 30' 0"
        val value = 10.0 + 29.0 / 60.0 + 59.9996 / 3600.0
        assertEquals("10/1,30/1,0/1000", exif(value, 0.0).latitude)
    }

    @Test fun minutesRoundingCarriesIntoDegrees() {
        val value = 10.0 + 59.0 / 60.0 + 59.9996 / 3600.0
        assertEquals("11/1,0/1,0/1000", exif(value, 0.0).latitude)
    }

    @Test fun polesAndAntimeridian() {
        assertEquals(ExifGpsValue("90/1,0/1,0/1000", "N", "180/1,0/1,0/1000", "E"), exif(90.0, 180.0))
        assertEquals(ExifGpsValue("90/1,0/1,0/1000", "S", "180/1,0/1,0/1000", "W"), exif(-90.0, -180.0))
        assertEquals(ExifGpsValue("0/1,0/1,0/1000", "N", "0/1,0/1,0/1000", "E"), exif(0.0, 0.0))
    }

    @Test fun roundTripWithinTolerance() {
        val samples = listOf(
            40.416775 to -3.703790, -33.868820 to 151.209296, 89.99999 to 179.99999, -89.99999 to -179.99999,
            0.000001 to -0.000001, 35.0 to 139.0, -0.5 to 0.5,
        )
        for ((lat, lon) in samples) {
            val back = ExifGps.fromExif(exif(lat, lon))
            assertNotNull(back)
            assertTrue("lat $lat -> ${back!!.latitude}", abs(back.latitude - lat) < 1e-5)
            assertTrue("lon $lon -> ${back.longitude}", abs(back.longitude - lon) < 1e-5)
        }
    }

    @Test fun parsesWholeSecondsAndDecimalRationals() {
        assertEquals(40.5, ExifGps.parseLatitude("40/1,30/1,0/1", "N")!!, 1e-9)
        assertEquals(-40.5, ExifGps.parseLatitude("40/1,30/1,0/1", "S")!!, 1e-9)
        assertEquals(-3.25, ExifGps.parseLongitude("3/1,15/1,0/1", "w")!!, 1e-9)
        assertEquals(40.5, ExifGps.parseLatitude("40/1, 30/1, 0/1", " N ")!!, 1e-9)
        assertEquals(40.5, ExifGps.parseLatitude("40,30,0", "N")!!, 1e-9)
        // seconds as a decimal rational: 1800/1 s = 30'
        assertEquals(40.5, ExifGps.parseLatitude("40/1,0/1,1800/1", "N")!!, 1e-9)
        assertEquals(40.5, ExifGps.parseLatitude("81/2,0/1,0/1", "N")!!, 1e-9)
        assertEquals(40.5, ExifGps.parseLatitude("40.5/1,0/1,0/1", "N")!!, 1e-9)
    }

    @Test fun rejectsMalformedInput() {
        assertNull(ExifGps.parseLatitude(null, "N"))
        assertNull(ExifGps.parseLatitude("40/1,30/1,0/1", null))
        assertNull(ExifGps.parseLatitude("40/1,30/1,0/1", "E"))
        assertNull(ExifGps.parseLongitude("40/1,30/1,0/1", "N"))
        assertNull(ExifGps.parseLatitude("40/1,30/1", "N"))
        assertNull(ExifGps.parseLatitude("40/0,30/1,0/1", "N"))
        assertNull(ExifGps.parseLatitude("abc,30/1,0/1", "N"))
        assertNull(ExifGps.parseLatitude("91/1,0/1,0/1", "N"))
        assertNull(ExifGps.parseLongitude("181/1,0/1,0/1", "E"))
        assertNull(ExifGps.fromExif("40/1,30/1,0/1", "N", null, null))
    }

    @Test fun coordinateValidation() {
        for ((lat, lon) in listOf(90.1 to 0.0, -90.1 to 0.0, 0.0 to 180.1, 0.0 to -180.1, Double.NaN to 0.0, 0.0 to Double.POSITIVE_INFINITY)) {
            try {
                GeoCoordinate(lat, lon)
                fail("$lat,$lon should be rejected")
            } catch (_: IllegalArgumentException) {
            }
        }
        GeoCoordinate(90.0, 180.0)
        GeoCoordinate(-90.0, -180.0)
    }
}
