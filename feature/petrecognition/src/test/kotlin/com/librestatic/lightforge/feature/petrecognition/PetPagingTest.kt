package com.librestatic.lightforge.feature.petrecognition

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PetPagingTest {
    @Test fun restorationStopsAfterTheVisibleRangeAndPreservesTheNextCursor() = runTest {
        val page = loadPetPages<Int>(95, { it.toString() }) { cursor ->
            val start = cursor?.toInt() ?: 0
            val end = start + PetPageSize
            PetPage((start until end).toList(), end.toString())
        }
        assertEquals((0 until 120).toList(), page.items)
        assertEquals("120", page.nextId)
    }

    @Test fun restorationStopsIfTheCollectionShrank() = runTest {
        val page = loadPetPages<String>(100, { it }) { cursor ->
            if (cursor == null) PetPage(listOf("a", "b"), "b")
            else PetPage(listOf("b", "c"), null)
        }
        assertEquals(listOf("a", "b", "c"), page.items)
        assertNull(page.nextId)
    }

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
