package com.librestatic.lightforge.core.database

import org.junit.Assert.assertEquals
import org.junit.Test

class UndatedPlaceTest {
    private val added = 1_790_000_000L

    @Test
    fun anOlderFileGoesToItsOwnDay() = assertEquals(1_500_000_000_000, undatedPlaceMillis(added, 1_500_000_000))

    @Test
    fun aFileWrittenAfterItCameStaysOnTheDayItCame() {
        assertEquals(added * 1_000, undatedPlaceMillis(added, added))
        assertEquals(added * 1_000, undatedPlaceMillis(added, added + 500))
    }

    @Test
    fun aDateThatACameraMadeUpDoesNotCount() {
        for (made in listOf(-1L, 0L, 315_532_800L)) assertEquals(added * 1_000, undatedPlaceMillis(added, made))
    }
}
