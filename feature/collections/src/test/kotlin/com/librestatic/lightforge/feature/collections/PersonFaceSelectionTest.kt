package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PersonFaceSelectionTest {
    private val card = PersonMemberCardUi(MediaKey("external_primary", 7), faceOrdinal = 0, displayName = "a.jpg")

    @Test
    fun aFaceStaysChosenWhenItsPhotoChanges() {
        val chosen = toggledFace(emptySet(), card.faceId)
        val changed = card.copy(isFavorite = true, displayName = "b.jpg", generationModified = 9)
        assertEquals(emptySet<PersonFaceId>(), toggledFace(chosen, changed.faceId))
    }

    @Test
    fun twoFacesOfOnePhotoAreDifferent() {
        assertNotEquals(card.faceId, card.copy(faceOrdinal = 1).faceId)
    }
}
