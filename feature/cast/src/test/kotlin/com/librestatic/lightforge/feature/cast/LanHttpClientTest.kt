package com.librestatic.lightforge.feature.cast

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LanHttpClientTest {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val url get() = "http://127.0.0.1:${server.localPort}/desc.xml"

    @After fun tearDown() = server.close()

    /** Accepts one connection, reads the request head, then runs [respond] on its output. */
    private fun serveOnce(respond: (java.io.OutputStream, String) -> Unit) {
        Thread {
            runCatching {
                server.accept().use { s ->
                    val request = StringBuilder()
                    val input = s.getInputStream()
                    while (!request.endsWith("\r\n\r\n")) request.append(input.read().toChar())
                    respond(s.getOutputStream(), request.toString())
                }
            }
        }.apply { isDaemon = true }.start()
    }

    @Test fun getsWithContentLength() {
        serveOnce { out, req ->
            assertTrue(req.startsWith("GET /desc.xml HTTP/1.1"))
            assertTrue(req.contains("Connection: close"))
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello".toByteArray())
        }
        val r = LanHttpClient().get(url)
        assertEquals(200, r.status)
        assertEquals("hello", r.body)
    }

    @Test fun postsBodyWithHeaders() {
        var seen = ""
        serveOnce { out, req ->
            seen = req
            out.write("HTTP/1.1 500 Err\r\nContent-Length: 2\r\n\r\nno".toByteArray())
        }
        val r = LanHttpClient().request("POST", url, mapOf("SOAPACTION" to "x"), "<a/>".toByteArray())
        assertEquals(500, r.status)
        assertTrue(seen.startsWith("POST /desc.xml HTTP/1.1"))
        assertTrue(seen.contains("SOAPACTION: x"))
        assertTrue(seen.contains("Content-Length: 4"))
    }

    @Test fun readsChunkedBodies() {
        serveOnce { out, _ ->
            out.write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n2;x=y\r\nde\r\n0\r\n\r\n".toByteArray())
        }
        assertEquals("abcde", LanHttpClient().get(url).body)
    }

    @Test fun readsUntilCloseWithoutLength() {
        serveOnce { out, _ -> out.write("HTTP/1.1 200 OK\r\n\r\nbody".toByteArray()) }
        assertEquals("body", LanHttpClient().get(url).body)
    }

    @Test fun doesNotFollowRedirects() {
        serveOnce { out, _ ->
            out.write("HTTP/1.1 302 Found\r\nLocation: http://evil.example/\r\nContent-Length: 0\r\n\r\n".toByteArray())
        }
        assertEquals(302, LanHttpClient().get(url).status)
    }

    @Test fun boundsBody() {
        serveOnce { out, _ -> out.write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n${"x".repeat(100)}".toByteArray()) }
        try {
            LanHttpClient(maxBodyBytes = 10).get(url)
            fail()
        } catch (_: IOException) {
        }
        serveOnce { out, _ -> out.write(("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" + "ff\r\n" + "x".repeat(255) + "\r\n0\r\n\r\n").toByteArray()) }
        try {
            LanHttpClient(maxBodyBytes = 10).get(url)
            fail()
        } catch (_: IOException) {
        }
    }

    @Test fun enforcesOverallDeadline() {
        serveOnce { out, _ ->
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n".toByteArray())
            repeat(20) { out.write('x'.code); out.flush(); Thread.sleep(50) }
        }
        val start = System.nanoTime()
        try {
            LanHttpClient(readTimeoutMs = 1_000, deadlineMs = 300).get(url)
            fail()
        } catch (_: IOException) {
        }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 900)
    }

    @Test fun rejectsNonHttpUrls() {
        for (u in listOf("https://127.0.0.1/", "file:///etc/passwd", "ftp://127.0.0.1/", "/relative")) {
            try {
                LanHttpClient().get(u)
                fail(u)
            } catch (_: IOException) {
            }
        }
    }
}
