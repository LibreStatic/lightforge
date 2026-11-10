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
}
