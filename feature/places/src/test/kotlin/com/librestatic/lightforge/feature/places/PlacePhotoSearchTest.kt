package com.librestatic.lightforge.feature.places

import com.librestatic.lightforge.core.model.MediaKey
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacePhotoSearchTest {
    private val gazetteer = OfflineGazetteer(BundledGazetteer.load())
    private val spanish = PlaceNames.of(listOf(Locale.forLanguageTag("es")))

    private fun photo(id: Long, lat: Double, lon: Double) = PlacePhoto(MediaKey("external", id), lat, lon, id, 1)

    private class Source(val byYear: Map<Int, List<PlacePhoto>>) : PlacesSource {
        var reads = 0
        override val revision: Flow<Long> = flowOf(0L)
        override suspend fun years() = byYear.keys.sorted()
        override suspend fun all(): List<PlacePhoto> = error("not used")

        override suspend fun query(bounds: PlaceBounds, year: Int?, limit: Int): PlacesPhotoPage {
            reads++
            return byYear.getValue(year!!).let { PlacesPhotoPage(it, it.size.toLong()) }
        }
    }

    private val source = Source(
        mapOf(
            2020 to listOf(photo(1, 35.6762, 139.6503), photo(2, 40.4168, -3.7038)),
            2024 to listOf(photo(11, 34.6937, 135.5023), photo(12, 35.67, 139.65)),
        )
    )

    private suspend fun ids(text: String, limit: Int = 100) =
        source.photosTakenIn(text, gazetteer, spanish, limit).map { it.key.mediaStoreId }

    @Test
    fun aCityOrCountryIsFoundInTheAppLanguageAndInEnglishAcrossYears() = runTest {
        assertEquals(listOf(12L, 1L), ids("Tokio"))
        assertEquals(listOf(12L, 1L), ids(" tokyo "))
        assertEquals(listOf(12L, 11L, 1L), ids("japón"))
        assertEquals(listOf(12L, 11L, 1L), ids("Japan"))
        assertEquals(listOf(2L), ids("españa"))
    }

    @Test
    fun otherTextReadsNothing() = runTest {
        assertTrue(ids("perro").isEmpty())
        assertTrue(ids("").isEmpty())
        assertTrue(ids("tok").isEmpty())
        assertEquals(0, source.reads)
    }

    @Test
    fun aTripIsFoundBehindMorePhotosFromHomeThanOneReadHolds() = runTest {
        val home = (100L until 2_600L).map { photo(it, -34.6037, -58.3816) }
        val library = home + photo(1, 35.6762, 139.6503) + photo(2, 34.6937, 135.5023)
        val capped = object : PlacesSource {
            override val revision: Flow<Long> = flowOf(0L)
            override suspend fun years() = listOf(2024)
            override suspend fun all(): List<PlacePhoto> = error("not used")

            override suspend fun query(bounds: PlaceBounds, year: Int?, limit: Int): PlacesPhotoPage {
                val inside = library.filter { bounds.contains(it.latitude, it.longitude) }.sortedByDescending { it.timelineSortMillis }
                return PlacesPhotoPage(inside.take(limit), inside.size.toLong())
            }
        }
        suspend fun found(text: String) = capped.photosTakenIn(text, gazetteer, spanish, 500).map { it.key.mediaStoreId }
        assertEquals(listOf(1L), found("Tokio"))
        assertEquals(listOf(2L, 1L), found("Japón"))
    }

    @Test
    fun aFilterAppliesBeforeTheLimit() = runTest {
        val old = source.photosTakenIn("Japan", gazetteer, spanish, 1) { it.timelineSortMillis < 10 }
        assertEquals(listOf(1L), old.map { it.key.mediaStoreId })
    }

    @Test
    fun anAreaCanCrossThe180thMeridian() {
        val area = boundsAround(listOf(OfflineGazetteer.CityEntry("Suva", "Fiji", "FJ", "", -18.14, 178.44)), 520.0)
        assertTrue(area.contains(-17.0, 177.0) && area.contains(-17.0, -179.0))
        assertTrue(!area.contains(-17.0, 0.0))
    }

    @Test
    fun theNewestPhotosFillTheLimitFirst() = runTest {
        assertEquals(listOf(12L), ids("Japan", limit = 1))
        assertEquals(1, source.reads)
    }
}
