package com.librestatic.lightforge.feature.cast

import java.net.NetworkInterface
import java.util.concurrent.LinkedBlockingQueue
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SsdpTest {
    @Test fun buildsMSearch() {
        val text = String(SsdpParser.buildMSearch(), Charsets.US_ASCII)
        assertTrue(text.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(text.contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"))
        assertTrue(text.contains("MAN: \"ssdp:discover\"\r\n"))
        assertTrue(text.endsWith("\r\n\r\n"))
    }

    @Test fun parsesResponseCaseInsensitive() {
        val a = SsdpParser.parse(
            "HTTP/1.1 200 OK\r\nCache-Control: max-age=1800\r\nlocation: http://10.0.0.5:49152/desc.xml\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nUsn: uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n",
        )!!
        assertEquals("http://10.0.0.5:49152/desc.xml", a.location)
        assertEquals(1800, a.maxAgeSeconds)
        assertEquals("uuid:abc", a.udn)
        assertTrue(a.isMediaRenderer)
        assertTrue(a.alive)
    }

    @Test fun parsesNotifyAliveAndByebye() {
        val alive = SsdpParser.parse(
            "NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nNT: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
                "NTS: ssdp:alive\r\nLOCATION: http://h/d.xml\r\nUSN: uuid:x::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n",
        )!!
        assertTrue(alive.alive)
        val bye = SsdpParser.parse(
            "NOTIFY * HTTP/1.1\r\nNT: urn:schemas-upnp-org:device:MediaRenderer:1\r\nNTS: ssdp:byebye\r\nUSN: uuid:x\r\n\r\n",
        )!!
        assertFalse(bye.alive)
        assertNull(bye.location)
    }

    @Test fun toleratesGarbage() {
        assertNull(SsdpParser.parse(""))
        assertNull(SsdpParser.parse("\u0000\u0001garbage"))
        assertNull(SsdpParser.parse("HTTP/1.1 500 Oops\r\nUSN: a\r\nST: b\r\nLOCATION: c\r\n\r\n"))
        assertNull(SsdpParser.parse("HTTP/1.1 200 OK\r\nST: x\r\n\r\n"))
        assertNull(SsdpParser.parse("HTTP/1.1 200 OK\r\nUSN: a\r\nST: x\r\n\r\n")) // no location
        assertNull(SsdpParser.parse("M-SEARCH * HTTP/1.1\r\nST: x\r\nUSN: y\r\n\r\n"))
        assertNull(SsdpParser.parse(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0)))
    }

    private class FakeSocket(val inbound: LinkedBlockingQueue<ByteArray>) : SsdpSocket {
        val sent = mutableListOf<ByteArray>()
        var closed = false
        override fun send(data: ByteArray) { sent += data }
        override fun receive(timeoutMs: Int): SsdpPacket? =
            inbound.poll(5, java.util.concurrent.TimeUnit.MILLISECONDS)?.let { SsdpPacket(it, null) }
        override fun close() { closed = true }
    }

    @Test fun discoveryEmitsRenderersOnly() = runBlocking {
        val q = LinkedBlockingQueue<ByteArray>()
        q.add("garbage".toByteArray())
        q.add(
            ("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\nUSN: uuid:r\r\nLOCATION: http://h/r\r\n\r\n").toByteArray(),
        )
        q.add(
            ("HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nUSN: uuid:m\r\nLOCATION: http://h/m\r\n\r\n").toByteArray(),
        )
        val socket = FakeSocket(q)
        var requested: NetworkInterface? = null
        val result = SsdpDiscovery(null, { requested = it; socket }).discover().take(1).toList()
        assertEquals("uuid:m", result.single().udn)
        assertEquals(1, socket.sent.size)
        assertTrue(socket.closed)
        assertNull(requested)
    }
}
