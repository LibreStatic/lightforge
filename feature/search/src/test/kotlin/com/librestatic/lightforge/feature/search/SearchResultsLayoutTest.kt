package com.librestatic.lightforge.feature.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchResultsLayoutTest {
    @Test
    fun petCheckSaysWhetherTheAnswerIsFinal() {
        assertEquals(PetCheck.Off, petCheckOf(on = false, wholeLibrary = true, checked = 0, total = 10))
        assertEquals(PetCheck.Off, petCheckOf(on = false, wholeLibrary = true, checked = 0, total = 0))
        // Paused after some or all photos were checked: that work still counts, and nothing checks the rest.
        assertEquals(PetCheck.Done, petCheckOf(on = false, wholeLibrary = true, checked = 10, total = 10))
        assertEquals(PetCheck.Partial(4, 10, false), petCheckOf(on = false, wholeLibrary = true, checked = 4, total = 10))
        assertEquals(PetCheck.Done, petCheckOf(on = true, wholeLibrary = false, checked = 10, total = 10))
        assertEquals(PetCheck.Partial(3, 10, true), petCheckOf(on = true, wholeLibrary = true, checked = 3, total = 10))
        assertEquals(PetCheck.Partial(0, 0, true), petCheckOf(on = true, wholeLibrary = true, checked = 0, total = 0))
    }
}
