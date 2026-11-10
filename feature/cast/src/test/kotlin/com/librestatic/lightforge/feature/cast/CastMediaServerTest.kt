package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CastMediaServerTest {
    private val data = ByteArray(1000) { (it % 251).toByte() }
    private val server = CastMediaServer(InetAddress.getByName("127.0.0.1"), maxConnections = 2, readTimeoutMs = 500)

    @After fun tearDown() = server.close()

    private fun source(mime: String = "video/mp4", length: Long? = data.size.toLong()) = object : CastSource {
        override val mimeType = mime
        override val length = length
        override fun openStream(offset: Long, length: Long?): InputStream {
            val end = if (length == null) data.size else (offset + length).toInt()
            return ByteArrayInputStream(data, offset.toInt(), end - offset.toInt())
        }
    }

    private class Resp(val code: Int, val headers: Map<String, String>, val body: ByteArray)

    private fun fetch(url: URL, method: String = "GET", range: String? = null): Resp {
        val c = url.openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 2000
        c.readTimeout = 2000
        range?.let { c.setRequestProperty("Range", it) }
        val code = c.responseCode
        val headers = c.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.first() }
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.readBytes() ?: ByteArray(0)
        return Resp(code, headers, body)
    }

    @Test fun servesFullWithDlnaHeaders() {
        val url = server.register(source(), "clip.mp4")
        assertTrue(url.path.endsWith("/clip.mp4"))
        assertTrue(Regex("/[0-9a-f]{32}/clip.mp4").matches(url.path))
        val r = fetch(url)
        assertEquals(200, r.code)
        assertArrayEquals(data, r.body)
        assertEquals("1000", r.headers["content-length"])
        assertEquals("bytes", r.headers["accept-ranges"])
        assertEquals("video/mp4", r.headers["content-type"])
        assertEquals("Streaming", r.headers["transfermode.dlna.org"])
        assertTrue(r.headers["contentfeatures.dlna.org"]!!.contains("DLNA.ORG_OP=01"))
    }

    @Test fun imagesAreInteractive() {
        val r = fetch(server.register(source("image/jpeg")))
        assertEquals("Interactive", r.headers["transfermode.dlna.org"])
        assertTrue(r.headers["contentfeatures.dlna.org"]!!.contains("DLNA.ORG_OP=00"))
    }

    @Test fun rangeRequests() {
        val url = server.register(source())
        val r = fetch(url, range = "bytes=10-19")
        assertEquals(206, r.code)
        assertArrayEquals(data.copyOfRange(10, 20), r.body)
        assertEquals("bytes 10-19/1000", r.headers["content-range"])
        assertEquals("10", r.headers["content-length"])
        val open = fetch(url, range = "bytes=990-")
        assertArrayEquals(data.copyOfRange(990, 1000), open.body)
        val clamped = fetch(url, range = "bytes=995-5000")
        assertEquals("bytes 995-999/1000", clamped.headers["content-range"])
    }

    @Test fun suffixRange() {
        val r = fetch(server.register(source()), range = "bytes=-100")
        assertEquals(206, r.code)
        assertArrayEquals(data.copyOfRange(900, 1000), r.body)
        assertEquals("bytes 900-999/1000", r.headers["content-range"])
        val big = fetch(server.register(source()), range = "bytes=-5000")
        assertEquals("bytes 0-999/1000", big.headers["content-range"])
    }

    @Test fun outOfRangeIs416() {
        val r = fetch(server.register(source()), range = "bytes=1000-")
        assertEquals(416, r.code)
        assertEquals("bytes */1000", r.headers["content-range"])
    }

    @Test fun invalidOrMultiRangeServesWhole() {
        val url = server.register(source())
        assertEquals(200, fetch(url, range = "bytes=0-1,5-6").code)
        assertEquals(200, fetch(url, range = "bytes=abc").code)
        assertEquals(200, fetch(url, range = "items=0-1").code)
    }

    @Test fun unknownLengthHasNoRanges() {
        val r = fetch(server.register(source(length = null)), range = "bytes=5-9")
        assertEquals(200, r.code)
        assertNull(r.headers["accept-ranges"])
        assertArrayEquals(data, r.body)
    }

    @Test fun headHasNoBody() {
        val r = fetch(server.register(source()), "HEAD")
        assertEquals(200, r.code)
        assertEquals("1000", r.headers["content-length"])
        assertEquals(0, r.body.size)
    }

    @Test fun badTokenIs404AndUnregisterWorks() {
        val url = server.register(source())
        assertEquals(404, fetch(URL("http://127.0.0.1:${server.port}/deadbeef")).code)
        assertEquals(404, fetch(URL("http://127.0.0.1:${server.port}/")).code)
        server.unregister(url)
        assertEquals(404, fetch(url).code)
    }

    @Test fun rawProtocolErrors() {
        server.start()
        fun raw(req: String): String = Socket("127.0.0.1", server.port).use {
            it.soTimeout = 2000
            it.getOutputStream().write(req.toByteArray())
            it.getOutputStream().flush()
            it.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
        }
        assertTrue(raw("garbage\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("GET /../etc/passwd HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 403"))
        assertTrue(raw("POST /x HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 405"))
        assertTrue(raw("GET x HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 400"))
    }

    @Test fun connectionLimitReturns503() {
        server.start()
        val idle = List(2) { Socket("127.0.0.1", server.port) } // hold both slots without sending a request
        try {
            Thread.sleep(100)
            Socket("127.0.0.1", server.port).use {
                it.soTimeout = 2000
                assertTrue(it.getInputStream().readBytes().toString(Charsets.ISO_8859_1).startsWith("HTTP/1.1 503"))
            }
        } finally {
            idle.forEach { it.close() }
        }
    }

    @Test fun readTimeoutDropsSilentClients() {
        server.start()
        Socket("127.0.0.1", server.port).use {
            it.soTimeout = 3000
            // server closes after its 500 ms read timeout, so read() sees EOF instead of timing out
            assertEquals(-1, it.getInputStream().read())
        }
    }

    @Test fun boundToGivenAddressOnly() {
        server.start()
        val bound = server.register(source()).host
        assertEquals("127.0.0.1", bound)
        assertFalse(server.port <= 0)
    }

    @Test fun closeStopsServing() {
        val url = server.register(source())
        assertEquals(200, fetch(url).code)
        server.close()
        try {
            fetch(url)
            fail("expected connection failure")
        } catch (_: java.io.IOException) {
        }
    }
}
