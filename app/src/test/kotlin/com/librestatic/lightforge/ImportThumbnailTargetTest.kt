package com.librestatic.lightforge

import org.junit.Assert.assertEquals
import org.junit.Test

class ImportThumbnailTargetTest {
    @Test
    fun largeTilesGetASharperPictureWithinTheLimit() {
        assertEquals(256, importThumbnailTarget(100))
        assertEquals(256, importThumbnailTarget(256))
        assertEquals(384, importThumbnailTarget(311))
        assertEquals(512, importThumbnailTarget(540))
        assertEquals(512, importThumbnailTarget(4000))
    }

    @Test
    fun theCacheFollowsTheHeapWithinLimits() {
        val mib = 1024L * 1024
        assertEquals((16 * mib).toInt(), importThumbnailCacheBytes(64 * mib))
        assertEquals((32 * mib).toInt(), importThumbnailCacheBytes(256 * mib))
        assertEquals((64 * mib).toInt(), importThumbnailCacheBytes(2048 * mib))
    }
}
