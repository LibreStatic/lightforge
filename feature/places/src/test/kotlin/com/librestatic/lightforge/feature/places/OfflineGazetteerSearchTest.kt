package com.librestatic.lightforge.feature.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineGazetteerSearchTest {
    private fun city(name: String, country: String, population: Long) =
        OfflineGazetteer.CityEntry(name, country, "XX", "", 0.0, 0.0, population)

    private val gazetteer =
        OfflineGazetteer(
            listOf(
                city("São Paulo", "Brazil", 12_000_000),
                city("Paris", "France", 2_100_000),
                city("Paris", "United States", 25_000),
                city("Port Paris", "Elsewhere", 900_000_000),
                city("Lyon", "France", 500_000),
                city("Zürich", "Switzerland", 400_000),
            )
        )

    @Test
    fun emptyOrBlankQueryReturnsNothing() {
        assertTrue(gazetteer.search("", 5).isEmpty())
        assertTrue(gazetteer.search("   ", 5).isEmpty())
        assertTrue(gazetteer.search("paris", 0).isEmpty())
    }

    @Test
    fun matchingIsCaseAndAccentInsensitive() {
        assertEquals("São Paulo", gazetteer.search("SAO pau", 5).single().name)
        assertEquals("Zürich", gazetteer.search("zurich", 5).single().name)
        assertEquals("Zürich", gazetteer.search("ZÜR", 5).single().name)
    }

    @Test
    fun prefixOutranksContainsThenPopulationBreaksTies() {
        val names = gazetteer.search("paris", 5).map { it.name to it.country }
        assertEquals(
            listOf("Paris" to "France", "Paris" to "United States", "Port Paris" to "Elsewhere"),
            names,
        )
    }

    @Test
    fun countryMatchesComeAfterNameMatches() {
        val result = gazetteer.search("fran", 5)
        assertEquals(listOf("Paris", "Lyon"), result.map { it.name })
    }

    @Test
    fun limitIsApplied() {
        assertEquals(2, gazetteer.search("a", 2).size)
    }

    @Test
    fun bundledDatasetFindsBuenosAires() {
        val bundled = OfflineGazetteer(BundledGazetteer.load())
        assertEquals("Buenos Aires", bundled.search("buenos", 3).first().name)
    }
}
