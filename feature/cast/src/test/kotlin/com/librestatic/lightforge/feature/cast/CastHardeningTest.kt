package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastHardeningTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    // --- Location policy

    @Test fun locationMustMatchSenderAndSubnet() {
        val local = InetAddress.getByName("192.168.1.20")
        val tv = InetAddress.getByName("192.168.1.50")
        assertTrue(LocationPolicy.isAcceptable("http://192.168.1.50:8080/d.xml", tv, local, 24))
        // Announced location is another host than the sender.
        assertFalse(LocationPolicy.isAcceptable("http://192.168.1.60:8080/d.xml", tv, local, 24))
        // Sender outside the Wi-Fi subnet (announcing its own address).
        val far = InetAddress.getByName("10.1.2.3")
        assertFalse(LocationPolicy.isAcceptable("http://10.1.2.3/d.xml", far, local, 24))
        // Unknown source and non-LAN or non-http locations.
        assertFalse(LocationPolicy.isAcceptable("http://192.168.1.50/d.xml", null, local, 24))
        assertFalse(LocationPolicy.isAcceptable("https://192.168.1.50/d.xml", tv, local, 24))
        assertFalse(LocationPolicy.isAcceptable("http://8.8.8.8/d.xml", InetAddress.getByName("8.8.8.8"), local, 24))
    }

    @Test fun subnetMath() {
        val a = InetAddress.getByName("10.0.5.9")
        assertTrue(LocationPolicy.sameSubnet(a, InetAddress.getByName("10.0.4.1"), 22))
        assertFalse(LocationPolicy.sameSubnet(a, InetAddress.getByName("10.0.8.1"), 22))
        assertTrue(LocationPolicy.sameSubnet(a, InetAddress.getByName("10.9.9.9"), 8))
        assertFalse(LocationPolicy.sameSubnet(a, InetAddress.getByName("10.0.5.9"), 40))
    }

    @Test fun deviceListIsCapped() {
        val list = DeviceList()
        fun dev(i: Int) = RendererDevice(
            "d$i", "uuid:$i", null, null, "http://10.0.0.1/",
            ServiceEndpoint("t", "http://10.0.0.1/c", null), null,
        )
        repeat(DeviceList.MAX_DEVICES) { assertTrue(list.add(dev(it))) }
        assertFalse(list.add(dev(1000)))
        assertEquals(DeviceList.MAX_DEVICES, list.devices.size)
        // An existing device can still be refreshed.
        assertTrue(list.add(dev(3).copy(friendlyName = "renamed")))
    }

    // --- Private guard

    @Test fun onlyMediaStoreUrisAreCastable() {
        assertTrue(CastPrivacy.isLibraryUri("content", "media"))
        assertFalse(CastPrivacy.isLibraryUri("content", "com.librestatic.lightforge.private"))
        assertFalse(CastPrivacy.isLibraryUri("file", null))
        assertFalse(CastPrivacy.isLibraryUri(null, null))
    }

    // --- DLNA headers

    @Test fun dlnaFeaturesAreConsistent() {
        val img = DlnaFeatures.contentFeatures("image/jpeg", lengthKnown = true)
        assertTrue(img.contains("DLNA.ORG_OP=00"))
        assertTrue(img.contains("DLNA.ORG_FLAGS=00D0"))
        assertEquals("Interactive", DlnaFeatures.transferMode("image/jpeg"))
        assertTrue(DlnaFeatures.contentFeatures("video/mp4", true).contains("DLNA.ORG_OP=01"))
        assertTrue(DlnaFeatures.contentFeatures("video/mp4", true).contains("DLNA.ORG_FLAGS=0170"))
        assertTrue(DlnaFeatures.contentFeatures("video/mp4", false).contains("DLNA.ORG_OP=00"))
        val didl = DidlLite.build("t", "http://10.0.0.1/x", "image/jpeg", CastKind.Image)
        assertTrue(didl.contains("DLNA.ORG_FLAGS=00D0"))
        assertFalse(DidlLite.build("t", "u", "video/mp4", CastKind.Video, lengthKnown = false).contains("OP=01"))
    }

    // --- Plans

    @Test fun locationStrippingForcesPhotoReencode() {
        val keep = PhotoCastPlan.decide("image/jpeg", 3000, 2000, 1, 1_000_000)
        assertEquals(PhotoCastPlan.Plan.Passthrough, keep)
        val strip = PhotoCastPlan.decide("image/jpeg", 3000, 2000, 1, 1_000_000, stripLocation = true)
        assertTrue(strip is PhotoCastPlan.Plan.Convert)
    }

    @Test fun oversizedVideoIsDownscaled() {
        fun probe(w: Int, h: Int) = VideoProbe("video/mp4", "video/avc", listOf("audio/mp4a-latm"), w, h)
        assertEquals(VideoCastPlan.Plan.Passthrough, VideoCastPlan.decide(probe(3840, 2160)))
        assertEquals(VideoCastPlan.Plan.Transcode(false, 2160), VideoCastPlan.decide(probe(7680, 4320)))
        assertEquals(VideoCastPlan.Plan.Transcode(false, 3840), VideoCastPlan.decide(probe(4320, 7680)))
        assertEquals(VideoCastPlan.Plan.Transcode(false, 1620), VideoCastPlan.decide(probe(5120, 2160)))
        assertEquals(1, VideoCastPlan.downscaledHeight(1, 1) / 2)
    }

    // --- MP4 location stripping

    private fun box(type: String, payload: ByteArray = ByteArray(0)): ByteArray {
        val size = 8 + payload.size
        return byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()) +
            type.toByteArray(Charsets.ISO_8859_1) + payload
    }

    @Test fun mp4LocationAtomIsBlankedWithoutChangingSizes() {
        val xyz = box("\u00a9xyz", "+48.8584+002.2945/".toByteArray())
        val udta = box("udta", xyz + box("name", "keep".toByteArray()))
        val moov = box("moov", box("mvhd", ByteArray(20)) + udta)
        val mdat = box("mdat", ByteArray(64) { 7 })
        val original = box("ftyp", "isom".toByteArray()) + moov + mdat
        val file = File.createTempFile("cast", ".mp4")
        try {
            file.writeBytes(original)
            assertEquals(1, Mp4LocationStripper.strip(file))
            val out = file.readBytes()
            assertEquals(original.size, out.size)
            val text = String(out, Charsets.ISO_8859_1)
            assertFalse(text.contains("+48.8584"))
            assertFalse(text.contains("\u00a9xyz"))
            assertTrue(text.contains("free"))
            assertTrue(text.contains("keep"))
            // The mdat payload is untouched.
            assertTrue(out.takeLast(64).all { it == 7.toByte() })
            assertEquals(0, Mp4LocationStripper.strip(file))
        } finally {
            file.delete()
        }
    }

    // --- Media server hardening

    private val servers = mutableListOf<CastMediaServer>()

    @After fun tearDown() = servers.forEach { it.close() }

    private fun newServer(
        readTimeoutMs: Int = 2_000,
        writeTimeoutMs: Int = 30_000,
        headerDeadlineMs: Long = 10_000,
        maxHeaderBytes: Int = 16 * 1024,
    ) = CastMediaServer(
        loopback,
        readTimeoutMs = readTimeoutMs,
        writeTimeoutMs = writeTimeoutMs,
        headerDeadlineMs = headerDeadlineMs,
        maxHeaderBytes = maxHeaderBytes,
    ).also(servers::add)

    private class Endless(val released: java.util.concurrent.atomic.AtomicBoolean = java.util.concurrent.atomic.AtomicBoolean()) : CastSource {
        override val mimeType = "video/mp4"
        override val length: Long? = null
        override fun openStream(offset: Long, length: Long?): InputStream = object : InputStream() {
            override fun read(): Int = 1
            override fun read(b: ByteArray, off: Int, len: Int): Int = len
        }
        override fun release() { released.set(true) }
    }

    private fun readUntilClosed(socket: Socket, withinMs: Long): Boolean {
        val end = System.nanoTime() + withinMs * 1_000_000
        socket.soTimeout = 200
        val buf = ByteArray(65536)
        while (System.nanoTime() < end) {
            try {
                if (socket.getInputStream().read(buf) < 0) return true
            } catch (_: java.net.SocketTimeoutException) {
            } catch (_: java.io.IOException) {
                return true
            }
        }
        return false
    }

    private fun get(url: URL, extra: String = ""): Socket {
        val s = Socket(url.host, url.port)
        s.getOutputStream().write("GET ${url.path} HTTP/1.1\r\nHost: x\r\n$extra\r\n".toByteArray())
        return s
    }

    @Test fun closeEndsLiveTransfers() {
        val server = newServer()
        val url = server.register(Endless())
        val s = get(url)
        s.getInputStream().read(ByteArray(1024))
        server.close()
        assertTrue(readUntilClosed(s, 3_000))
    }

    @Test fun unregisterClosesThatTokensConnectionsAndReleases() {
        val server = newServer()
        val src = Endless()
        val url = server.register(src)
        val s = get(url)
        s.getInputStream().read(ByteArray(1024))
        server.unregister(url)
        assertTrue(readUntilClosed(s, 3_000))
        assertTrue(src.released.get())
    }

    @Test fun slowHeadersAreDropped() {
        val server = newServer(headerDeadlineMs = 400)
        val url = server.register(Endless())
        val s = Socket(url.host, url.port)
        val out = s.getOutputStream()
        out.write("GET ${url.path} HTTP/1.1\r\n".toByteArray())
        // Drip a header one byte at a time; the deadline, not the per-read timeout, ends it.
        Thread {
            runCatching { "X-Slow: ".forEach { out.write(it.code); out.flush(); Thread.sleep(120) } }
        }.start()
        assertTrue(readUntilClosed(s, 3_000))
    }

    @Test fun oversizedHeadersAreRejected() {
        val server = newServer(maxHeaderBytes = 1024)
        val url = server.register(Endless())
        val s = Socket(url.host, url.port)
        val sb = StringBuilder("GET ${url.path} HTTP/1.1\r\n")
        repeat(40) { sb.append("X-$it: ").append("a".repeat(100)).append("\r\n") }
        sb.append("\r\n")
        runCatching { s.getOutputStream().write(sb.toString().toByteArray()) }
        val reply = StringBuilder()
        s.soTimeout = 2_000
        runCatching { s.getInputStream().bufferedReader().forEachLine { reply.appendLine(it) } }
        assertTrue(reply.startsWith("HTTP/1.1 400"))
    }

    @Test fun onlyTheSelectedRendererMayConnect() {
        val server = newServer()
        val url = server.register(Endless())
        server.restrictTo(InetAddress.getByName("192.0.2.99"))
        val s = Socket(url.host, url.port)
        s.getOutputStream().write("GET ${url.path} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
        assertTrue(readUntilClosed(s, 3_000))
        server.restrictTo(loopback)
        val ok = get(url)
        ok.soTimeout = 2_000
        assertTrue(String(ok.getInputStream().readNBytes(12)).startsWith("HTTP/1.1 200"))
        ok.close()
    }

    @Test fun stalledWritesAreClosedByTheWatchdog() {
        val server = newServer(writeTimeoutMs = 400)
        val url = server.register(Endless())
        // Never read: the socket buffers fill, the server's write blocks and the watchdog closes it.
        val s = Socket(url.host, url.port)
        s.receiveBufferSize = 4096
        s.getOutputStream().write("GET ${url.path} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
        Thread.sleep(2_500)
        val t0 = System.nanoTime()
        val closed = readUntilClosed(s, 15_000)
        println("WATCHDOG closed=$closed after ${(System.nanoTime() - t0) / 1_000_000} ms")
        assertTrue(closed)
    }
}
