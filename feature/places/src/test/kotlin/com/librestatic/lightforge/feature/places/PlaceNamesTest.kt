package com.librestatic.lightforge.feature.places

import com.librestatic.lightforge.core.model.MediaKey
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceNamesTest {
    private val cities = BundledGazetteer.load()
    private val gazetteer = OfflineGazetteer(cities)

    private fun names(tag: String) = PlaceNames.of(listOf(Locale.forLanguageTag(tag)))

    private fun city(name: String) = cities.single { it.name == name }

    private fun photo(id: Long, lat: Double, lon: Double) = PlacePhoto(MediaKey("external", id), lat, lon, id, 1)

    private val photos = listOf(
        photo(1, 35.6762, 139.6503), photo(2, 35.67, 139.65), photo(3, 35.68, 139.65), // Tokyo
        photo(4, 40.4168, -3.7038), photo(5, 40.41, -3.70), // Madrid
        photo(6, 39.5, -2.0), // Spain, away from any listed city
        photo(7, -45.0, -140.0), // the ocean
    )

    @Test
    fun countriesAndCitiesFollowTheLanguage() {
        assertEquals("España", names("es").country(city("Madrid")))
        assertEquals("Japón", names("es").country(city("Tokyo")))
        assertEquals("Tokio", names("es").city(city("Tokyo")))
        assertEquals("Japon", names("fr").country(city("Tokyo")))
        assertEquals("Londres", names("fr").city(city("London")))
        assertEquals("Japão", names("pt").country(city("Tokyo")))
        assertEquals("Tóquio", names("pt").city(city("Tokyo")))
        assertEquals("Giappone", names("it").country(city("Tokyo")))
        assertEquals("Monaco di Baviera", names("it").city(city("Munich")))
        assertEquals("Spanien", names("de").country(city("Madrid")))
        assertEquals("Mailand", names("de").city(city("Milan")))
    }

    @Test
    fun englishShowsTheBundledNamesUnchanged() {
        cities.forEach {
            assertEquals(it.name, names("en-GB").city(it))
            assertEquals(it.country, names("en-GB").country(it))
            assertEquals(it.admin1, names("en-GB").region(it))
        }
    }

    @Test
    fun citiesWithoutATranslatedNameKeepTheirOwn() {
        assertEquals("Osaka", names("es").city(city("Osaka")))
        assertEquals("Mar del Plata", names("de").city(city("Mar del Plata")))
        assertEquals("Córdoba", names("es-AR").city(city("Cordoba")))
    }

    @Test
    fun theFirstLanguageTheAppHasDecides() {
        fun of(vararg tags: String) = PlaceNames.of(tags.map(Locale::forLanguageTag)).city(city("London"))
        assertEquals("Londres", of("ja-JP", "es-AR", "it-IT"))
        assertEquals("London", of("ja-JP"))
        assertEquals("London", of())
    }

    @Test
    fun portugalAndBrazilKeepTheirOwnNames() {
        assertEquals("Nova York", names("pt-BR").city(city("New York")))
        assertEquals("Nova Iorque", names("pt-PT").city(city("New York")))
        assertEquals("Londres", names("pt-PT").city(city("London")))
    }

    @Test
    fun theLineUnderACityNamesTheRegionOnlyWhenItAddsSomething() {
        assertEquals("Cataluña, España", names("es").regionAndCountry(city("Barcelona")))
        assertEquals("Catalonia, Spain", names("en").regionAndCountry(city("Barcelona")))
        assertEquals("España", names("es").regionAndCountry(city("Madrid")))
        assertEquals("México", names("es").regionAndCountry(city("Mexico City")))
        assertEquals("Entre Ríos, Argentina", names("es").regionAndCountry(city("Parana")))
    }

    @Test
    fun everyTranslatedNameBelongsToAListedPlace() {
        val known = cities.flatMap { listOf("${it.name},${it.countryCode}", "${it.admin1},${it.countryCode}") }.toSet()
        assertEquals(emptySet<String>(), LocalizedCityNames.keys - known)
    }

    @Test
    fun rowsAreTranslatedButKeepTheirIdsAndOrder() {
        val english = namePlaces(photos, gazetteer::reverseGeocode)
        val spanish = namePlaces(photos, gazetteer::reverseGeocode, names = names("es"))
        assertEquals(listOf("Tokio", "Madrid"), spanish.take(2).map { it.name })
        assertEquals(listOf("Japón", "España"), spanish.take(2).map { it.region })
        assertTrue(spanish.any { it.id == "country:Spain" && it.name == "España" && it.region == null })
        assertEquals(
            english.map { it.id to it.photos }.sortedBy { it.first },
            spanish.map { it.id to it.photos }.sortedBy { it.first },
        )
        assertEquals(english.map { it.englishName }.toSet(), spanish.map { it.englishName }.toSet())
    }

    @Test
    fun aLabelInEitherLanguageFindsTheRow() {
        val places = namePlaces(photos, gazetteer::reverseGeocode, names = names("es"))
        for (label in listOf("Tokio", "Tokyo", "japon", "Japan")) {
            assertEquals(label, listOf("Tokio"), places.filter { it.isCalled(label) }.map { it.name })
        }
        assertEquals(2, places.count { it.isCalled("España") })
        assertEquals(2, places.count { it.isCalled("Spain") })
    }

    @Test
    fun thePickerFindsPlacesInTheAppLanguageAndInEnglish() {
        val es = names("es")
        fun first(query: String) = gazetteer.search(query, 6, es).first().name
        assertEquals("London", first("londres"))
        assertEquals("London", first("London"))
        assertEquals("Tokyo", first("toki"))
        assertEquals("Tokyo", first("tokyo"))
        assertEquals(setOf("Madrid", "Barcelona"), gazetteer.search("espana", 6, es).map { it.name }.toSet())
        assertEquals(setOf("Madrid", "Barcelona"), gazetteer.search("Spain", 6, es).map { it.name }.toSet())
        // The language can change while the same list is in use.
        assertEquals("London", gazetteer.search("londra", 6, names("it")).first().name)
        assertTrue(gazetteer.search("londra", 6, es).isEmpty())
    }
}
