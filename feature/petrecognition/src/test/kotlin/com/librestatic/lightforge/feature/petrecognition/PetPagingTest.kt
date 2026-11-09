package com.librestatic.lightforge.feature.petrecognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PetPagingTest {
    @Test fun appendKeepsOrderAndTakesTheNewCursor() {
        val merged = PetPage(listOf("a", "b"), "b").appended(PetPage(listOf("c", "d"), "d")) { it }
        assertEquals(listOf("a", "b", "c", "d"), merged.items)
        assertEquals("d", merged.nextId)
    }

    @Test fun appendDropsDuplicatesAndEndsWhenThereIsNoCursor() {
        val merged = PetPage(listOf("a", "b"), "b").appended(PetPage(listOf("b", "c"), null)) { it }
        assertEquals(listOf("a", "b", "c"), merged.items)
        assertNull(merged.nextId)
    }

    @Test fun nearEndOnlyWithinThePrefetchDistance() {
        assertTrue(petNearEnd(lastVisible = 41, total = 50))
        assertTrue(petNearEnd(lastVisible = 49, total = 50))
        assertFalse(petNearEnd(lastVisible = 20, total = 50))
        assertFalse(petNearEnd(lastVisible = 0, total = 0))
        assertTrue(petNearEnd(lastVisible = 2, total = 5))
    }
}
