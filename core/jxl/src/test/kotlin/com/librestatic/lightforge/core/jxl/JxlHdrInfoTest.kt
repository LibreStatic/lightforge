package com.librestatic.lightforge.core.jxl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JxlHdrInfoTest {
    // width, height, orientation, flags, bps, exponentBits, transfer, primaries, intensityTarget
    private fun info(transfer: Int, primaries: Int) =
        JxlInfo.fromNative(intArrayOf(64, 32, 1, 0, 10, 0, transfer, primaries, 1000))

    @Test fun pqWithRec2100PrimariesIsHdr() {
        val parsed = info(transfer = 16, primaries = 9)!!
        assertTrue(parsed.isHdr)
        assertTrue(parsed.hasRec2100Primaries)
        assertEquals(JxlTransfer.Pq, parsed.transfer)
        assertEquals(1000, parsed.intensityTargetNits)
    }

    @Test fun hlgIsHdr() {
        assertTrue(info(18, 9)!!.isHdr)
    }

    @Test fun srgbIsNotHdrAndNotRec2100() {
        val parsed = info(13, 1)!!
        assertFalse(parsed.isHdr)
        assertFalse(parsed.hasRec2100Primaries)
    }
}
