package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.LanHttpClient
import com.librestatic.lightforge.feature.cast.WifiState
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import org.jupnp.model.message.StreamRequestMessage
import org.jupnp.model.message.UpnpRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone is 127.0.0.1/8, the fake renderer is 127.0.0.2: same "subnet", different host. */
class LanStreamClientTest {
    private val phone = InetAddress.getByName("127.0.0.1") as Inet4Address
    private val wifi = WifiState.Connected(phone, "lo", null, 8)
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.2"))
    private val base get() = "http://127.0.0.2:${server.localPort}"
    private val config = object : org.jupnp.transport.spi.AbstractStreamClientConfiguration(
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }, 5,
    ) {}

    @After fun tearDown() = server.close()

    private fun client(maxBody: Int = 512 * 1024) = LanStreamClient(LanHttpClient(maxBodyBytes = maxBody, deadlineMs = 3_000), wifi, config)

    private fun serve(respond: (OutputStream, String) -> Unit) {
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

    private fun ok(body: String, type: String = "text/xml") = { out: OutputStream, _: String ->
        out.write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray())
    }

    private fun get(uri: String) = client().sendRequest(StreamRequestMessage(UpnpRequest.Method.GET, URI(uri)))

    @Test fun fetchesADescriptor() {
        serve(ok("<root><device/></root>"))
        val response = get("$base/d.xml")
        assertNotNull(response)
        assertEquals(200, response!!.operation.statusCode)
        assertTrue(response.bodyString.contains("<root>"))
    }

    @Test fun postsSoapWithHeaders() {
        var seen = ""
        serve { out, req ->
            seen = req
            val body = "<s:Envelope xmlns:s=\"x\"/>"
            out.write("HTTP/1.1 500 Err\r\nContent-Type: text/xml\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
        }
        val message = StreamRequestMessage(UpnpRequest.Method.POST, URI("$base/ctl"), "<a/>")
        message.headers.add("SOAPACTION", "\"urn:x#Play\"")
        message.headers.add("USER-AGENT", "jupnp")
        val response = client().sendRequest(message)!!
        assertEquals(500, response.operation.statusCode)
        assertTrue(seen, seen.startsWith("POST /ctl HTTP/1.1"))
        assertTrue(seen, seen.contains("SOAPACTION: \"urn:x#Play\""))
        // Only the raw client's own User-Agent goes out.
        assertEquals(1, Regex("(?i)user-agent:").findAll(seen).count())
    }

    @Test fun redirectsAreNotFollowed() {
        serve { out, _ -> out.write("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.3/x\r\nContent-Length: 0\r\n\r\n".toByteArray()) }
        assertEquals(302, get("$base/d.xml")!!.operation.statusCode)
    }

    @Test fun hostileBodiesAreDropped() {
        serve(ok("<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><root>&x;</root>"))
        assertNull(get("$base/d.xml"))
    }

    @Test fun deepNestingIsDropped() {
        serve(ok("<a>".repeat(100_000) + "</a>".repeat(100_000)))
        assertNull(client(maxBody = 1024 * 1024).sendRequest(StreamRequestMessage(UpnpRequest.Method.GET, URI("$base/d.xml"))))
    }

    @Test fun leadingGarbageAndByteOrderMarksCannotSmuggleADeepDocument() {
        val deep = "<a>".repeat(100_000) + "</a>".repeat(100_000)
        for (body in listOf("x<?xml version=\"1.0\"?>$deep", "\uFEFFx<?xml version=\"1.0\"?>$deep", "\uFEFF$deep")) {
            serve(ok(body))
            assertNull(client(maxBody = 2 * 1024 * 1024).sendRequest(StreamRequestMessage(UpnpRequest.Method.GET, URI("$base/d.xml"))))
        }
    }

    @Test fun garbagePrefixDoesNotSkipTheHostCheck() {
        val body = "x<?xml version=\"1.0\"?><root><URLBase>http://127.0.0.9/</URLBase><device/></root>"
        serve(ok(body))
        assertNull(get("$base/d.xml"))
    }

    @Test fun aByteOrderMarkedDescriptionStillWorks() {
        serve(ok("\uFEFF<root><device/></root>"))
        assertNotNull(get("$base/d.xml"))
    }

    @Test fun addressesThatAreNotStrictDottedQuadsNeverResolve() {
        val c = client()
        for (host in listOf("127.2", "127.0.2", "127.0.0.2.5", "0x7f.0.0.2", "127.000.000.002", "2130706434", "127.0.0.256")) {
            assertFalse(host, c.isAllowedTarget(URI("http://$host/x")))
        }
    }

    @Test fun oversizedBodiesAreDropped() {
        serve(ok("<a>" + "x".repeat(2_000) + "</a>"))
        assertNull(client(maxBody = 1_000).sendRequest(StreamRequestMessage(UpnpRequest.Method.GET, URI("$base/d.xml"))))
    }

    @Test fun descriptionPointingAtAnotherHostIsDropped() {
        val services = "<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>%s</controlURL></service>"
        for (control in listOf("https://127.0.0.2/c", "http://127.0.0.1/c", "http://127.0.0.9/c", "file:///etc/passwd")) {
            val s = ServerSocket(0, 1, InetAddress.getByName("127.0.0.2"))
            try {
                Thread {
                    runCatching {
                        s.accept().use { c ->
                            c.getInputStream().read(ByteArray(1024))
                            val body = "<root><device><serviceList>${services.format(control)}</serviceList></device></root>"
                            c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                        }
                    }
                }.apply { isDaemon = true }.start()
                val r = client().sendRequest(StreamRequestMessage(UpnpRequest.Method.GET, URI("http://127.0.0.2:${s.localPort}/d.xml")))
                assertNull("accepted $control", r)
            } finally {
                s.close()
            }
        }
    }

    @Test fun targetsOutsideTheWifiNetworkNeverGetARequest() {
        val c = client()
        assertFalse(c.isAllowedTarget(URI("http://8.8.8.8/x")))
        assertFalse(c.isAllowedTarget(URI("https://127.0.0.2/x")))
        assertFalse(c.isAllowedTarget(URI("file:///etc/passwd")))
        assertFalse(c.isAllowedTarget(URI("http://example.com/x")))
        assertFalse(c.isAllowedTarget(URI("http://user@127.0.0.2/x")))
        // The phone itself is not a renderer.
        assertFalse(c.isAllowedTarget(URI("http://127.0.0.1/x")))
        assertTrue(c.isAllowedTarget(URI("http://127.0.0.2:8080/x")))
        assertNull(get("http://8.8.8.8/x"))
        assertNull(get("http://127.0.0.1:${server.localPort}/x"))
    }

    @Test fun unreachableRenderersGiveNoResponse() {
        val port = server.localPort
        server.close()
        assertNull(get("http://127.0.0.2:$port/d.xml"))
    }

    @Test fun otherMethodsAreRefused() {
        assertNull(client().sendRequest(StreamRequestMessage(UpnpRequest.Method.SUBSCRIBE, URI("$base/e"))))
    }
}
