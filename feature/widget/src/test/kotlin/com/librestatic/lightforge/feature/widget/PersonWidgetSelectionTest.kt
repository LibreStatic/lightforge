package com.librestatic.lightforge.feature.widget

import com.librestatic.lightforge.core.database.WidgetPersonRow
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonWidgetSelectionTest {
    private val ana = WidgetPersonRow("c-1", "Ana")

    @Test fun firstPhotoWhenNothingShownYet() =
        assertEquals(PersonWidgetContent.Photo("Ana", 1), PersonWidgetSelection.next(ana, listOf(1, 2, 3), null))

    @Test fun advancesPastPreviousAndWraps() {
        assertEquals(PersonWidgetContent.Photo("Ana", 3), PersonWidgetSelection.next(ana, listOf(1, 2, 3), 2))
        assertEquals(PersonWidgetContent.Photo("Ana", 1), PersonWidgetSelection.next(ana, listOf(1, 2, 3), 3))
    }

    @Test fun vanishedPreviousRestartsAtFirst() =
        assertEquals(PersonWidgetContent.Photo("Ana", 1), PersonWidgetSelection.next(ana, listOf(1, 2), 99))

    @Test fun hiddenOrDeletedPersonIsEmpty() =
        assertEquals(PersonWidgetContent.Empty, PersonWidgetSelection.next(null, listOf(1, 2), 1))

    @Test fun aPersonWithoutANameStillShowsPhotos() =
        assertEquals(PersonWidgetContent.Photo(null, 1), PersonWidgetSelection.next(WidgetPersonRow("c-2", null), listOf(1, 2), null))

    @Test fun noShowablePhotosIsEmpty() =
        assertEquals(PersonWidgetContent.Empty, PersonWidgetSelection.next(ana, emptyList(), 1))
}
