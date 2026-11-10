package com.librestatic.lightforge.feature.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonWidgetSelectionTest {
    @Test fun firstPhotoWhenNothingShownYet() =
        assertEquals(PersonWidgetContent.Photo("Ana", 1), PersonWidgetSelection.next("Ana", listOf(1, 2, 3), null))

    @Test fun advancesPastPreviousAndWraps() {
        assertEquals(PersonWidgetContent.Photo("Ana", 3), PersonWidgetSelection.next("Ana", listOf(1, 2, 3), 2))
        assertEquals(PersonWidgetContent.Photo("Ana", 1), PersonWidgetSelection.next("Ana", listOf(1, 2, 3), 3))
    }

    @Test fun vanishedPreviousRestartsAtFirst() =
        assertEquals(PersonWidgetContent.Photo("Ana", 1), PersonWidgetSelection.next("Ana", listOf(1, 2), 99))

    @Test fun hiddenDeletedOrUnnamedPersonIsEmpty() =
        assertEquals(PersonWidgetContent.Empty, PersonWidgetSelection.next(null, listOf(1, 2), 1))

    @Test fun noShowablePhotosIsEmpty() =
        assertEquals(PersonWidgetContent.Empty, PersonWidgetSelection.next("Ana", emptyList(), 1))
}
