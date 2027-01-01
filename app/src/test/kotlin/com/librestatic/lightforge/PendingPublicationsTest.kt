package com.librestatic.lightforge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PendingPublicationsTest {
    @Test fun mergeKeepsPreviousCountWhenAFamilyFailsToList() {
        val merged = mergePendingCounts(mapOf("gif" to 2, "collage" to 1), mapOf("gif" to null, "collage" to 0, "motion" to 3))
        assertEquals(mapOf("gif" to 2, "collage" to 0, "motion" to 3), merged)
    }

    @Test fun monitorSumsEveryFamilyAndSurvivesAFailingOne() = runBlocking {
        var gifFails = false
        val monitor = PendingPublicationsMonitor(mapOf(
            "collage" to { 1 }, "gif" to { if (gifFails) error("unreadable") else 2 }, "motion" to { 0 },
        ))
        assertEquals(0, monitor.count.value)
        monitor.refresh()
        assertEquals(3, monitor.count.value)
        gifFails = true
        monitor.refresh()
        assertEquals(3, monitor.count.value)
    }
}
