package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubberEdgesTest {
    @Test
    fun theFingerAndTheHandleAreInTheSamePlace() {
        assertEquals(0f, scrubFraction(x = 5f, width = 220f, edge = 10f), 0f)
        assertEquals(0f, scrubFraction(x = 10f, width = 220f, edge = 10f), 0f)
        assertEquals(0.5f, scrubFraction(x = 110f, width = 220f, edge = 10f), 0f)
        assertEquals(1f, scrubFraction(x = 210f, width = 220f, edge = 10f), 0f)
        assertEquals(1f, scrubFraction(x = 219f, width = 220f, edge = 10f), 0f)
    }
}
