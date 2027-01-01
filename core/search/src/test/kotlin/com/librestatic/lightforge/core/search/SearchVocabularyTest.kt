package com.librestatic.lightforge.core.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchVocabularyTest {
    @Test
    fun `people and pet aliases cover every supported language`() {
        assertAliases(SearchConcept.Me, "Me", "Yo", "Moi", "Eu", "Io", "Ich")
        assertAliases(
            SearchConcept.People,
            "person", "personas", "visages", "pessoas", "volti", "Gesichter",
        )
        assertAliases(
            SearchConcept.Dog,
            "dog", "dogs", "perro", "perros", "chien", "chiens",
            "cão", "cães", "cane", "cani", "Hund", "Hunde",
        )
        assertAliases(
            SearchConcept.Cat,
            "cat", "cats", "gato", "gatos", "chat", "chats",
            "gatto", "gatti", "Katze", "Katzen",
        )
    }

    @Test
    fun `all discovery concepts accept localized and multiword aliases`() {
        val expectations = mapOf(
            "Fotos" to SearchConcept.Image,
            "Vidéos" to SearchConcept.Video,
            "Côte" to SearchConcept.Beach,
            "Montanhas" to SearchConcept.Mountain,
            "Städte" to SearchConcept.City,
            "Piogge" to SearchConcept.Rain,
            "Dokumente" to SearchConcept.Document,
            "Capturas de tela" to SearchConcept.Screenshot,
            "Appareil photo" to SearchConcept.Camera,
            "Landschaften" to SearchConcept.Landscape,
            "Cuisine" to SearchConcept.Food,
        )

        expectations.forEach { (alias, concept) ->
            assertEquals(alias, concept, SearchVocabulary.resolve(alias))
        }
    }

    @Test
    fun `aliases are case accent and punctuation insensitive`() {
        assertEquals(SearchConcept.Dog, SearchVocabulary.resolve("CÃES"))
        assertEquals(SearchConcept.City, SearchVocabulary.resolve("stadte"))
        assertEquals(SearchConcept.Screenshot, SearchVocabulary.resolve("captures d'ecran"))
    }

    @Test
    fun `spellings keep the typed word and its other forms only`() {
        assertEquals(
            setOf("perro", "perros", "perra", "perras", "perrito", "perritos", "perrita", "perritas"),
            SearchVocabulary.spellings("Perro"),
        )
        assertEquals(setOf("dogs", "dog"), SearchVocabulary.spellings("dogs"))
        assertEquals(setOf("cat", "cats"), SearchVocabulary.spellings("cat"))
        assertEquals(setOf("chat", "chats", "chatte", "chattes", "chaton", "chatons"), SearchVocabulary.spellings("chat"))
        assertEquals(setOf("cane", "cani"), SearchVocabulary.spellings("cane"))
        assertEquals(setOf("bicycle"), SearchVocabulary.spellings("bicycle"))
        assertEquals(emptySet<String>(), SearchVocabulary.spellings(" "))
    }

    @Test
    fun `pets are found inside longer queries but words shared with other languages are not`() {
        assertEquals(setOf(SearchConcept.Dog), SearchVocabulary.petsNamedIn("mi perro en la playa", "es"))
        assertEquals(setOf(SearchConcept.Dog, SearchConcept.Cat), SearchVocabulary.petsNamedIn("dog and cat", "en"))
        assertEquals(emptySet<SearchConcept>(), SearchVocabulary.petsNamedIn("chat with mom", "en"))
        assertEquals(setOf(SearchConcept.Cat), SearchVocabulary.petsNamedIn("chat noir", "fr"))
        assertEquals(emptySet<SearchConcept>(), SearchVocabulary.petsNamedIn("red car", "en"))
    }

    @Test
    fun `everyday pet words of each language ask for the pet`() {
        val words = mapOf(
            "es" to (listOf("perros", "perrito", "perritas", "perra", "cachorro") to listOf("gatos", "gatito", "gata")),
            "pt" to (listOf("cachorro", "cachorros", "cachorrinho", "cadela") to listOf("gato", "gatinhos", "gata")),
            "fr" to (listOf("chien", "chiot", "chiots", "chienne") to listOf("chat", "chaton", "chatons")),
            "it" to (listOf("cane", "cucciolo", "cuccioli", "cagnolino") to listOf("gatto", "gattino", "gatta")),
            "de" to (listOf("Hunde", "Welpe", "Welpen", "Hündin") to listOf("Katzen", "Kätzchen", "Kater")),
        )
        words.forEach { (language, pets) ->
            pets.first.forEach { assertEquals(it, SearchConcept.Dog, SearchVocabulary.petAskedFor(it, language)) }
            pets.second.forEach { assertEquals(it, SearchConcept.Cat, SearchVocabulary.petAskedFor(it, language)) }
        }
        assertEquals(null, SearchVocabulary.petAskedFor("playa", "es"))
    }

    @Test
    fun `a word shared with another language is an animal only where it means one`() {
        assertEquals(null, SearchVocabulary.petAskedFor("chat", "en"))
        assertEquals(null, SearchVocabulary.petAskedFor("Chats", "es"))
        assertEquals(null, SearchVocabulary.petAskedFor("cane", "en"))
        assertEquals(SearchConcept.Cat, SearchVocabulary.petAskedFor("chat", null))
        assertEquals(listOf("chat"), SearchQueryParser(language = "en").parse("chat").normalizedTerms)
        assertEquals(listOf("cat"), SearchQueryParser(language = "fr").parse("chat").normalizedTerms)
        assertEquals(false, "chat" in SearchVocabulary.wordsFor(SearchConcept.Cat, "en"))
        assertEquals(true, "gatito" in SearchVocabulary.wordsFor(SearchConcept.Cat, "en"))
    }

    @Test
    fun `names of food and other animals are not a search for a pet`() {
        listOf("hot dog", "perro caliente en la plaza", "Cachorro-quente", "cachorro quente", "pez gato").forEach {
            assertEquals(it, emptySet<SearchConcept>(), SearchVocabulary.petsNamedIn(it, "es"))
        }
        assertEquals(setOf(SearchConcept.Dog), SearchVocabulary.petsNamedIn("dog eating a hot dog", "en"))
        assertEquals(listOf("cachorro", "quente"), SearchQueryParser(language = "pt").parse("cachorro quente").normalizedTerms)
    }

    private fun assertAliases(concept: SearchConcept, vararg aliases: String) {
        aliases.forEach { alias -> assertEquals(alias, concept, SearchVocabulary.resolve(alias)) }
    }
}
