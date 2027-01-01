package com.librestatic.lightforge.core.ml

import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectiveCleanupKeepTest {
    private val a = MediaKey("external_primary", 1)
    private val b = MediaKey("external_primary", 2)
    private val gone = MediaKey("external_primary", 9)

    @Test fun storedChoiceWinsWhileStillAMember() = assertEquals(b, effectiveCleanupKeep(a, b, listOf(a, b)))

    @Test fun missingChoiceFallsBackToRecommendation() = assertEquals(a, effectiveCleanupKeep(a, null, listOf(a, b)))

    @Test fun choiceOfADepartedCopyFallsBackToRecommendation() =
        assertEquals(a, effectiveCleanupKeep(a, gone, listOf(a, b)))
}
