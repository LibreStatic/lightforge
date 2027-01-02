package com.librestatic.lightforge.core.thumbnail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GainmapHeaderScanTest {
    @Test
    fun findsNeedleInsideTheReadLength() {
        val data = "xxhdrgm:Version=1yy".toByteArray()
        assertTrue(containsAscii(data, data.size, "hdrgm"))
    }

    @Test
    fun ignoresBytesPastTheReadLength() {
        val data = "xxhdrgm".toByteArray()
        assertFalse(containsAscii(data, 4, "hdrgm"))
        assertFalse(containsAscii(ByteArray(0), 0, "hdrgm"))
    }

    @Test
    fun recognisesXmpAndIso21496Headers() {
        assertTrue(advertises("....hdrgm:Version=1"))
        assertTrue(advertises("....urn:com:apple:photo:2020:aux:hdrgainmap"))
        assertTrue(advertises("....urn:iso:std:iso:ts:21496:-1"))
        assertTrue(advertises("\u0000\u0000\u0000\u001cftypavif....infe....tmap"))
    }

    @Test
    fun plainHeadersAndStrayTmapOutsideIsoBmffStaySdr() {
        assertFalse(advertises("....JFIF....tmap"))
        assertFalse(advertises("\u0000\u0000\u0000\u001cftypheic....infe....hvc1"))
        assertFalse(advertises("tmap"))
    }

    private fun advertises(header: String): Boolean {
        val data = header.toByteArray()
        return headerAdvertisesGainmap(data, data.size)
    }
}
