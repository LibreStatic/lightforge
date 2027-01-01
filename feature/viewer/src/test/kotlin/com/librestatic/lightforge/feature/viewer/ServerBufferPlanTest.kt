package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerBufferPlanTest {
    private val memory = 64L shl 20
    private val video = 1_000_000L

    private fun needed(remaining: Long, server: Long?, stalls: Int = 0, ranOut: Boolean = stalls > 0, bytes: Long? = video, speed: Float = 1f) =
        ServerBufferPlan.neededMillis(remaining, bytes, server, stalls, ranOut, speed, memory)

    @Test fun aFastServerStartsAtOnce() = assertEquals(1_000, needed(60_000, 5_000_000))

    @Test fun aServerALittleSlowerWaitsForWhatItCannotKeepUpWith() {
        val need = needed(60_000, 1_000_000)
        assertEquals(9_000, need)
        // The rest arrives before it is needed: loading it takes no longer than playing the whole.
        assertTrue((60_000 - need) * video / 1_000_000 <= 60_000)
    }

    @Test fun aMuchSlowerServerIsLimitedByMemory() {
        assertEquals((memory * 0.9 / video * 1_000).toLong(), needed(600_000, 300_000))
        assertEquals(40_000 - (40_000 * 0.255).toLong(), needed(40_000, 300_000))
    }

    @Test fun itWaitsLongerEachTimeItRunsOut() {
        val fast = 5_000_000L
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), (1..6).map { needed(600_000, fast, it) })
        // The measure that turned out too good is trusted less.
        assertTrue(needed(60_000, 1_000_000, 2) > needed(60_000, 1_000_000, 1))
        assertTrue(needed(60_000, 1_000_000, 1) > needed(60_000, 1_000_000, 0))
        // Moving to another point is not running out.
        assertEquals(1_000, needed(600_000, fast, stalls = 3, ranOut = false))
    }

    @Test fun nearTheEndItNeverWaitsForMoreThanWhatIsLeft() {
        assertEquals(500, needed(500, 100_000))
        assertEquals(0, needed(0, 100_000, 3))
        assertEquals(1_500, needed(1_500, 5_000_000, 4))
    }

    @Test fun withoutTheRateOfTheVideoOrOfTheServerOnlyTheLeastIsAsked() {
        assertEquals(1_000, needed(60_000, 100_000, bytes = null))
        assertEquals(1_000, needed(60_000, null))
        assertEquals(4_000, needed(60_000, null, 2))
    }

    @Test fun fasterPlaybackNeedsMore() = assertTrue(needed(60_000, 1_500_000, speed = 2f) > needed(60_000, 1_500_000))

    @Test fun memoryFollowsTheDevice() {
        assertEquals(48L shl 20, ServerBufferPlan.memoryBytes(192L shl 20))
        assertEquals(128L shl 20, ServerBufferPlan.memoryBytes(1024L shl 20))
    }

    @Test fun theMeterForgetsWhatIsOld() {
        val meter = ServerVideoMeter()
        assertNull(meter.bytesPerSecond)
        meter.add(100_000, 1_000_000_000)
        assertNull(meter.bytesPerSecond)
        repeat(10) { meter.add(10_000_000, 1_000_000_000) }
        repeat(9) { meter.add(1_000_000, 1_000_000_000) }
        assertEquals(1_000_000L, meter.bytesPerSecond)
        meter.reset()
        assertNull(meter.bytesPerSecond)
    }
}
