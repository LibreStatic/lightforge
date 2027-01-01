package com.librestatic.lightforge.feature.places

import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceNamingTest {
    private val gazetteer = OfflineGazetteer(BundledGazetteer.load())

    private fun photo(id: Long, lat: Double, lon: Double, at: Long = id) =
        PlacePhoto(MediaKey("external", id), lat, lon, at, 1)

    private fun name(photos: List<PlacePhoto>) = namePlaces(photos, gazetteer::reverseGeocode)

    @Test
    fun searchUsesPhotoCentroidInsteadOfRoundedCellCentre() {
        val rounded = gazetteer.reverseGeocode(-34.5, -58.7)
        assertEquals("Malvinas Argentinas", rounded?.city?.name)
        val rows = name(listOf(photo(1, -34.466, -58.749), photo(2, -34.467, -58.748)))
        val chip = rows.toPlaceSuggestions().single()
        assertEquals("Tortuguitas", chip.label)
        assertEquals(2L, chip.count)
        assertEquals(-34.4667, chip.latitude, 0.00001)
        assertEquals(-58.75, chip.longitude, 0.00001)
        assertEquals(10.0, chip.zoom, 0.0)
    }

    @Test
    fun photosAroundACityShareOneRowAndMostPhotosComeFirst() {
        val places =
            name(
                listOf(
                    photo(1, -34.6037, -58.3816),
                    photo(2, -34.59, -58.38),
                    photo(3, -34.61, -58.39),
                    photo(4, 48.8566, 2.3522),
                )
            )
        assertEquals(listOf("Buenos Aires", "Paris"), places.map { it.name })
        assertEquals(3, places[0].photos.size)
        assertEquals("Argentina", places[0].region)
        assertEquals(10.0, places[0].zoom, 0.0)
    }

    @Test
    fun photosInsideARowAreNewestFirst() {
        val places = name(listOf(photo(1, 48.85, 2.35, at = 10), photo(2, 48.86, 2.36, at = 30)))
        assertEquals(listOf(2L, 1L), places.single().photos.map { it.key.mediaStoreId })
    }

    @Test
    fun aPhotoFarFromAnyCityFallsBackToTheCountry() {
        // About 300 km from the nearest catalogued city: none within 25 km, still inside 500 km.
        val places = name(listOf(photo(1, -48.0, -70.0)))
        assertEquals("Argentina", places.single().name)
        assertNull(places.single().region)
        assertEquals(5.0, places.single().zoom, 0.0)
    }

    @Test
    fun aPhotoInTheMiddleOfTheOceanIsNamedByItsCoordinates() {
        val places = name(listOf(photo(1, -45.0, -140.0)))
        assertEquals("45.00° S, 140.00° W", places.single().name)
        assertTrue(places.single().id.startsWith("cell:"))
    }

    @Test
    fun unusableCoordinatesAreSkippedAndNothingIsNamedForNoPhotos() {
        assertTrue(name(emptyList()).isEmpty())
        assertTrue(name(listOf(photo(1, Double.NaN, 0.0), photo(2, 95.0, 0.0))).isEmpty())
    }

    @Test
    fun geocodesOncePerCellNotPerPhoto() {
        var calls = 0
        val photos = (1L..200).map { photo(it, -34.60 + it * 0.00001, -58.38) }
        namePlaces(photos, resolve = { lat, lon ->
            calls++
            gazetteer.reverseGeocode(lat, lon)
        })
        assertEquals(1, calls)
    }

    @Test
    fun cellsBeyondEveryRadiusAreNamedAfterTheNearestCityOrCoordinates() {
        val far = listOf(photo(1, -34.6, -58.38))
        val nothing = { _: Double, _: Double -> null }
        assertEquals(listOf("34.60\u00b0 S, 58.38\u00b0 W"), namePlaces(far, nothing).map { it.name })
        val remote = { _: Double, _: Double ->
            OfflineGazetteer.ReverseGeocodeResult(
                OfflineGazetteer.CityEntry("Ushuaia", "Argentina", "AR", "", -54.8, -68.3), 900.0
            )
        }
        assertEquals(listOf("Near Ushuaia"), namePlaces(far, remote, "Near %1\$s").map { it.name })
        assertEquals(1, namePlaces(far, remote).size)
    }
}
