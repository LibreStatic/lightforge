package com.librestatic.lightforge.feature.collections

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentSelectionTest {
    @Test
    fun documentsKeepTheOrderTheyWereChosenIn() {
        val chosen = listOf("c", "a", "b").fold(emptyList<String>(), ::toggledDocument)
        assertEquals(listOf("c", "a", "b"), chosen)
        assertEquals(listOf("c", "b"), toggledDocument(chosen, "a"))
    }

    @Test
    fun aFullSelectionTakesNoMoreButLetsGo() {
        val full = List(MaxSelectedDocuments) { "$it" }
        assertEquals(full, toggledDocument(full, "one more"))
        assertEquals(full.drop(1), toggledDocument(full, "0"))
    }
}
