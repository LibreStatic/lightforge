package com.librestatic.lightforge.feature.places

import com.librestatic.lightforge.core.model.MediaKey
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesAreaTest {
    private val zone = ZoneOffset.UTC

    private fun photo(id: Long, latitude: Double, longitude: Double, day: String) =
        PlacePhoto(MediaKey("external", id), latitude, longitude, LocalDate.parse(day).atTime(12, 0).toInstant(zone).toEpochMilli(), 1)

    private val photos = listOf(
        photo(1, -34.60, -58.38, "2026-12-01"),
        photo(2, -34.61, -58.39, "2026-12-01"),
        photo(3, -34.62, -58.40, "2026-12-01"),
        photo(4, 41.38, 2.17, "2025-06-10"),
        photo(5, -34.60, -58.38, "2024-01-01"),
    )

    @Test
    fun onlyThePhotosInViewAndOfTheYearAreShown() {
        val home = PlaceBounds(-59.0, -35.0, -58.0, -34.0)
        assertEquals(listOf(1L, 2L, 3L, 5L), photosInArea(photos, home, null, zone).map { it.key.mediaStoreId })
        assertEquals(listOf(5L), photosInArea(photos, home, 2024, zone).map { it.key.mediaStoreId })
        // A view across the 180th meridian goes from its west edge round to its east one.
        assertEquals(listOf(4L), photosInArea(photos, PlaceBounds(0.0, 0.0, -170.0, 60.0), null, zone).map { it.key.mediaStoreId })
        assertEquals(listOf(2026, 2025, 2024), placeYears(photos, zone))
    }

    @Test
    fun eachDayHasATitleAndFullRows() {
        val rows = placesRows(photos, 2, zone)
        assertEquals(
            listOf("day-2026-12-01", "2", "1", "day-2025-06-10", "1", "day-2024-01-01", "1"),
            rows.map { if (it is PlacesRow.Photos) it.photos.size.toString() else it.key },
        )
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun aTapFindsTheClosestPhotoWithinReach() {
        assertEquals(1L, nearestPhoto(photos, -34.6005, -58.3805, 14.0, 40.0)?.key?.mediaStoreId)
        assertNull(nearestPhoto(photos, -30.0, -50.0, 14.0, 40.0))
        // From far away the same distance on the ground is well within reach.
        assertEquals(4L, nearestPhoto(photos, 43.0, 4.0, 3.0, 40.0)?.key?.mediaStoreId)
    }

    @Test
    fun aPointIsCentredAboveTheList() {
        val at = OfflineMapCamera(-34.6, -58.4, 10.0)
        assertEquals(at.latitude, centredInFreeArea(at, 0.0, 0.0).latitude, 1e-9)
        // With the list over the bottom half, the camera looks south of the point so that it shows higher up.
        assertTrue(centredInFreeArea(at, 0.0, 400.0).latitude < at.latitude)
        assertEquals(at.longitude, centredInFreeArea(at, 0.0, 400.0).longitude, 0.0)
    }

    @Test
    fun raisingTheListKeepsTheSamePlaceInTheMiddleOfTheFreeMap() {
        val sheet = PlacesSheetState(PlacesSheetStop.Peek)
        sheet.measure(peek = 200f, half = 1100f, full = 2000f)
        // The point of the map view in the middle of what the list leaves free.
        fun middle(height: Float) = (2000f - sheet.covering(height)) / 2 + sheet.mapShift(height)
        listOf(200f, 650f, 1100f, 2000f).forEach { assertEquals(middle(200f), middle(it), 0.01f) }
        assertEquals(0f, sheet.mapShift(200f), 0f)
        // The map never comes off the list: its lower edge stays under it.
        assertTrue(sheet.mapShift(1100f) < sheet.covering(1100f))
    }

    @Test
    fun theListStopsWhereItIsLeftOrFlicked() {
        val heights = listOf(100f, 500f, 900f)
        assertEquals(PlacesSheetStop.Peek, settleStop(250f, 0f, heights))
        assertEquals(PlacesSheetStop.Half, settleStop(350f, 0f, heights))
        assertEquals(PlacesSheetStop.Full, settleStop(510f, 2000f, heights))
        assertEquals(PlacesSheetStop.Peek, settleStop(490f, -2000f, heights))
        assertEquals(PlacesSheetStop.Half, settleStop(890f, -2000f, heights))
    }

    @Test
    fun heatStyleIsLocalAndDrawsTheDetailedMapOverTheWorld() {
        val world = File("/data/user/0/app/files/world.pmtiles")
        val plain = JSONObject(OfflineMapStyle.heat(world, null, null, true, "es"))
        fun ids(style: JSONObject) = style.getJSONArray("layers").let { l -> (0 until l.length()).map { l.getJSONObject(it).getString("id") } }
        assertEquals("photo-heat", ids(plain).last())
        assertTrue("city-labels" in ids(plain))
        assertFalse(ids(plain).any { it.startsWith("detail") })
        val detailed = ids(JSONObject(OfflineMapStyle.heat(world, BundledBasemap.pack, File("/data/user/0/app/files/city.pmtiles"), false, "en")))
        assertTrue(detailed.indexOf("detail-earth") > detailed.indexOf("world-places"))
        assertTrue("detail-street-names" in detailed)
        assertEquals("photo-heat", detailed.last())
    }

    @Test
    fun everyPhotoIsAPointOfTheHeat() {
        val points = JSONObject(heatPoints(photos)).getJSONArray("features").getJSONObject(0).getJSONObject("geometry")
        assertEquals(photos.size, points.getJSONArray("coordinates").length())
        assertEquals(-58.38, points.getJSONArray("coordinates").getJSONArray(0).getDouble(0), 0.0)
        assertEquals(0, JSONObject(heatPoints(emptyList())).getJSONArray("features").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates").length())
    }
}
