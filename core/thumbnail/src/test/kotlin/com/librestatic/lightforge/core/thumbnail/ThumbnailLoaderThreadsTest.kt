package com.librestatic.lightforge.core.thumbnail

import org.junit.Assert.assertEquals
import org.junit.Test

class ThumbnailLoaderThreadsTest {
    @Test
    fun howManyAreReadAtOnceChangesBothWays() {
        val loader = ThumbnailLoader(ThumbnailSource { _, _ -> error("unused") }, maxCacheBytes = 1_000)
        assertEquals(3, loader.threads)
        for (count in listOf(8, 1, 5, 3)) {
            loader.setThreads(count)
            assertEquals(count, loader.threads)
        }
        loader.close()
    }
}
