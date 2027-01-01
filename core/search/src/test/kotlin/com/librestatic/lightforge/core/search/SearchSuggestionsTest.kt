package com.librestatic.lightforge.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSuggestionsTest {
    @Test fun revokedLocationAccessImmediatelyHidesCachedPlaces() {
        val people = listOf(PersonSuggestion("p1", "Ana", 2))
        val cached = SearchSuggestions(people, listOf(PlaceSuggestion("City", 0.0, 0.0, 8.0, 2)))
        assertEquals(cached, cached.forLocationAccess(true))
        assertEquals(SearchSuggestions(people), cached.forLocationAccess(false))
    }

    @Test fun `only named clusters are suggested, most photos first, capped`() {
        val candidates = listOf(
            PersonCandidate("a", "Ana", 5),
            PersonCandidate("b", null, 50),
            PersonCandidate("c", "   ", 40),
            PersonCandidate("d", " Bruno ", 9),
        ) + (1..10).map { PersonCandidate("p$it", "P$it", it) }

        val people = namedPeople(candidates)

        assertEquals(MaxPeopleSuggestions, people.size)
        assertEquals(listOf("P10", "Bruno", "P9"), people.take(3).map { it.name })
        assertTrue(people.none { it.id == "b" || it.id == "c" })
    }

    @Test fun `clusters with unsearchable ids or no members are skipped and query uses the parser token`() {
        val people = namedPeople(
            listOf(
                PersonCandidate("Face-1", "Eve", 3),
                PersonCandidate("bad id!", "Mallory", 9),
                PersonCandidate("e", "Empty", 0),
            ),
        )

        assertEquals(listOf("Eve"), people.map { it.name })
        assertEquals("person:face-1", people.single().query)
        assertEquals(listOf("face-1"), SearchQueryParser().parse(people.single().query).personIds)
    }

    @Test fun `empty types are hidden and order is stable`() {
        assertTrue(typeSuggestions(TypeCounts()).isEmpty())

        val types = typeSuggestions(
            TypeCounts(screenshots = 4, selfies = 2, videos = 1, raw = 3, documents = 7),
        )

        assertEquals(
            listOf(
                TypeSuggestionKind.Screenshots, TypeSuggestionKind.Selfies, TypeSuggestionKind.Videos,
                TypeSuggestionKind.Raw, TypeSuggestionKind.Documents,
            ),
            types.map { it.kind },
        )
    }

    @Test fun `selfies and RAW chips run the type filters the parser understands`() {
        val types = typeSuggestions(TypeCounts(selfies = 3, raw = 2)).associateBy { it.kind }

        val selfies = SearchQueryParser().parse(types.getValue(TypeSuggestionKind.Selfies).query!!)
        val raw = SearchQueryParser().parse(types.getValue(TypeSuggestionKind.Raw).query!!)
        assertTrue(selfies.selfieOnly && !selfies.rawOnly && selfies.normalizedTerms.isEmpty())
        assertTrue(raw.rawOnly && !raw.selfieOnly && raw.normalizedTerms.isEmpty())
    }

    private val buenosAires = ResolvedPlace("Buenos Aires", "Argentina", -34.6, -58.4, 3.0)

    @Test fun `cells of the same city are summed and ordered by count`() {
        val resolve = { lat: Double, _: Double ->
            if (lat < 0) buenosAires else ResolvedPlace("Paris", "France", 48.9, 2.35, 4.0)
        }

        val places = aggregatePlaces(
            listOf(PlaceCell(-34.6, -58.4, 10), PlaceCell(-34.5, -58.5, 15), PlaceCell(48.9, 2.3, 20)),
            resolve,
        )

        assertEquals(listOf("Buenos Aires", "Paris"), places.map { it.label })
        assertEquals(listOf(25L, 20L), places.map { it.count })
        assertEquals(CityZoom, places[0].zoom, 0.0)
        assertEquals(-34.6, places[0].latitude, 0.0)
    }

    @Test fun `far cells fall back to the country at its photo centroid and very far cells are dropped`() {
        val resolve = { lat: Double, _: Double ->
            when {
                lat > 80 -> null
                lat > 0 -> buenosAires.copy(distanceKm = 900.0)
                else -> buenosAires.copy(distanceKm = 200.0)
            }
        }

        val places = aggregatePlaces(
            listOf(PlaceCell(-30.0, -60.0, 1), PlaceCell(-32.0, -62.0, 3), PlaceCell(10.0, 0.0, 99), PlaceCell(85.0, 0.0, 99)),
            resolve,
        )

        val country = places.single()
        assertEquals("Argentina", country.label)
        assertEquals(CountryZoom, country.zoom, 0.0)
        assertEquals(4L, country.count)
        assertEquals((-30.0 * 1 + -32.0 * 3) / 4, country.latitude, 1e-9)
    }

    @Test fun `places are capped and no geotags means no group`() {
        assertTrue(aggregatePlaces(emptyList(), { _, _ -> buenosAires }).isEmpty())

        val cells = (1..10).map { PlaceCell(it.toDouble(), 0.0, it.toLong()) }
        val places = aggregatePlaces(cells, { lat, _ -> ResolvedPlace("City${lat.toInt()}", "X", lat, 0.0, 1.0) })

        assertEquals(MaxPlaceSuggestions, places.size)
        assertEquals("City10", places.first().label)
    }

    @Test fun `empty suggestions report empty`() {
        assertTrue(SearchSuggestions.Empty.isEmpty)
        assertTrue(!SearchSuggestions(types = typeSuggestions(TypeCounts(videos = 1))).isEmpty)
    }
}
