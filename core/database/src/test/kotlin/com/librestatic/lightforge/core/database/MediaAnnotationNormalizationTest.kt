package com.librestatic.lightforge.core.database

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAnnotationNormalizationTest {
    @Test fun tagKeysDropCaseDiacriticsAndExtraSpaces() {
        assertEquals("new york", normalizeMediaTag("  New   YORK "))
        assertEquals("arbol", normalizeMediaTag("Árbol"))
        assertEquals("c++", normalizeMediaTag("C++"))
        assertEquals("", normalizeMediaTag("   "))
    }

    @Test fun descriptionSearchTextMatchesSearchTermNormalization() {
        assertEquals("playa de cadiz hoy", normalizeAnnotationText("Playa de Cádiz, hoy!"))
        assertEquals("playa", MediaAnnotationEntity("v", 1, 0, "PLAYA", 0).searchText)
    }
}
