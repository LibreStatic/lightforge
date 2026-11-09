package com.librestatic.lightforge.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

class TagEditorTest {
    @Test
    fun tagKeyFoldsCaseAccentsAndSpaces() {
        assertEquals("cafe de paris", tagKey("  Café   de PARIS "))
    }

    @Test
    fun parseSplitsAtCommasAndDropsBlanks() {
        assertEquals(listOf("beach", "sun set"), parseTagInput(" beach, ,sun set,"))
    }

    @Test
    fun suggestionsMatchPrefixAndExcludeAppliedAndExact() {
        val available = listOf("Travel", "trip", "Tree", "travel", "Beach")
        assertEquals(listOf("Travel", "trip"), tagSuggestions("tr", available, listOf("tree")))
        assertEquals(listOf("Travel", "trip", "Tree"), tagSuggestions("TR", available, emptyList()))
        assertEquals(listOf("trip"), tagSuggestions("tri", available, emptyList()))
        assertEquals(emptyList<String>(), tagSuggestions("trip", available, emptyList()))
    }

    @Test
    fun suggestionsUseTheLastCommaSeparatedPartAndNothingForBlank() {
        assertEquals(listOf("Beach"), tagSuggestions("sun, be", listOf("Beach", "Sunny"), emptyList()))
        assertEquals(emptyList<String>(), tagSuggestions("  ", listOf("Beach"), emptyList()))
    }

    @Test
    fun suggestionsAreLimited() {
        val many = (1..20).map { "tag$it" }
        assertEquals(3, tagSuggestions("tag", many, emptyList(), limit = 3).size)
    }
}
