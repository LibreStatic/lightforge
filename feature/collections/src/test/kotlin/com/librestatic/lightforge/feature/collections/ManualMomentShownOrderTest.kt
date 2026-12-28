package com.librestatic.lightforge.feature.collections

import org.junit.Assert.assertEquals
import org.junit.Test

class ManualMomentShownOrderTest {
    private val order = listOf("a", "shot", "b")

    @Test
    fun screenshotsStayOutUntilIncluded() {
        assertEquals(listOf("a", "b"), manualMomentShownOrder(order, setOf("shot"), includeSpecial = false))
        assertEquals(order, manualMomentShownOrder(order, setOf("shot"), includeSpecial = true))
    }

    @Test
    fun onlyScreenshotsLeavesNothingUnlessIncluded() {
        assertEquals(emptyList<String>(), manualMomentShownOrder(listOf("shot"), setOf("shot"), includeSpecial = false))
    }

    @Test
    fun theCoverIsTheFirstPhotoUntilOneIsChosen() {
        assertEquals("a", manualMomentCover(order, null))
        assertEquals("b", manualMomentCover(order, "b"))
        assertEquals("a", manualMomentCover(listOf("a", "b"), "shot"))
        assertEquals(null, manualMomentCover(emptyList(), "b"))
    }
}
