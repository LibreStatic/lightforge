package com.librestatic.lightforge.feature.petrecognition

import org.junit.Assert.assertEquals
import org.junit.Test

class PetPhotoSelectionTest {
    @Test
    fun touchingAPhotoAddsItAndThenRemovesIt() {
        assertEquals(setOf("a", "b"), toggledPetSelection(setOf("a"), "b"))
        assertEquals(setOf("a"), toggledPetSelection(setOf("a", "b"), "b"))
    }

    @Test
    fun aFullSelectionTakesNoMoreButLetsGo() {
        val full = List(MaxSelectedPetPhotos) { "$it" }.toSet()
        assertEquals(full, toggledPetSelection(full, "one more"))
        assertEquals(full - "0", toggledPetSelection(full, "0"))
    }
}
