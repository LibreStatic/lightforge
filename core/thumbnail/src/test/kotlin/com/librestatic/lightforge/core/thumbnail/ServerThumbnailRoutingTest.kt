package com.librestatic.lightforge.core.thumbnail

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.ServerVolume
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerThumbnailRoutingTest {
    private class ToServers : Exception()

    @Test fun onlyPhotosOfServersAreAskedOfTheirOwnLoader() {
        val loader = ThumbnailLoader({ _, _ -> error("the device must not be asked") }, 1_000, servers = { throw ToServers() })
        val server = ThumbnailRequest(MediaKey(ServerVolume, 7), 1, 10, 10)
        val device = ThumbnailRequest(MediaKey("external_primary", 7), 1, 10, 10)

        assertTrue(runCatching { loader.cached(server) }.exceptionOrNull() is ToServers)
        assertTrue(runCatching { runBlocking { loader.load(server) } }.exceptionOrNull() is ToServers)
        assertEquals(null, loader.cached(device))
        // Without Android there is no picture; what counts is where it was asked.
        assertFalse(runCatching { runBlocking { loader.load(device) } }.exceptionOrNull() is ToServers)
    }
}
