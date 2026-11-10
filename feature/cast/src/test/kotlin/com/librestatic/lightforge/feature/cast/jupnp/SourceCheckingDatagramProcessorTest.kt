package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import org.jupnp.model.UnsupportedDataException
import org.jupnp.transport.impl.DatagramProcessorImpl
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Test

class SourceCheckingDatagramProcessorTest {
    private val phone = InetAddress.getByName("192.168.1.20") as Inet4Address
    private val wifi = WifiState.Connected(phone, "wlan0", null, 24)

    private fun response(
        location: String,
        nt: String = "urn:schemas-upnp-org:device:MediaRenderer:1",
        usn: String = "uuid:1::urn:schemas-upnp-org:device:MediaRenderer:1",
    ): ByteArray =
        ("HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: $location\r\n" +
            "ST: $nt\r\nUSN: $usn\r\nSERVER: x UPnP/1.0 y/1\r\n\r\n").toByteArray()

    private fun read(
        processor: SourceCheckingDatagramProcessor,
        source: String,
        location: String,
        nt: String = "urn:schemas-upnp-org:device:MediaRenderer:1",
        usn: String = "uuid:1::$nt",
    ) {
        val bytes = response(location, nt, usn)
        val packet = DatagramPacket(bytes, bytes.size, InetAddress.getByName(source), 1900)
        processor.read(phone, packet)
    }

    private fun rejected(block: () -> Unit) {
        try {
            block()
            fail("expected rejection")
        } catch (_: UnsupportedDataException) {
        }
    }

    private fun processor(perSource: Int = 4, rejected: RejectedAnnouncements = RejectedAnnouncements(), maxSources: Int = 256) =
        SourceCheckingDatagramProcessor(DatagramProcessorImpl(), wifi, perSource, rejected, maxSources)

    @Test fun acceptsALocationOwnedByTheSenderOnTheSubnet() {
        val bytes = response("http://192.168.1.50:8080/d.xml")
        val packet = DatagramPacket(bytes, bytes.size, InetAddress.getByName("192.168.1.50"), 1900)
        assertNotNull(processor().read(phone, packet))
    }

    @Test fun rejectsALocationThatIsNotTheSender() {
        rejected { read(processor(), "192.168.1.50", "http://192.168.1.99/d.xml") }
    }

    @Test fun rejectsLocationsOffTheSubnetOrNotHttp() {
        rejected { read(processor(), "10.0.0.5", "http://10.0.0.5/d.xml") }
        rejected { read(processor(), "192.168.1.50", "https://192.168.1.50/d.xml") }
        rejected { read(processor(), "192.168.1.50", "http://127.0.0.1/d.xml") }
    }

    @Test fun oneHostCannotMakeThePhoneFollowMoreThanAFewLocations() {
        val p = processor(perSource = 2)
        read(p, "192.168.1.50", "http://192.168.1.50:1/d.xml")
        read(p, "192.168.1.50", "http://192.168.1.50:2/d.xml")
        // Known locations keep refreshing; new ones from the same host are dropped.
        read(p, "192.168.1.50", "http://192.168.1.50:1/d.xml")
        rejected { read(p, "192.168.1.50", "http://192.168.1.50:3/d.xml") }
    }

    @Test fun aChattyHostDoesNotLockOtherDevicesOut() {
        val p = processor(perSource = 4)
        for (port in 1..64) runCatching { read(p, "192.168.1.60", "http://192.168.1.60:$port/d.xml") }
        // A TV on another address still gets through, however many locations the first host announced.
        read(p, "192.168.1.70", "http://192.168.1.70:8080/d.xml")
    }

    @Test fun printersAndRoutersDoNotUseUpTheBudget() {
        val p = processor(perSource = 1)
        // Not renderer announcements: neither followed nor counted against anything.
        for (i in 1..100) {
            rejected {
                read(p, "192.168.1.${100 + i % 100}", "http://192.168.1.${100 + i % 100}/d.xml",
                    nt = "urn:schemas-upnp-org:device:InternetGatewayDevice:1")
            }
        }
        read(p, "192.168.1.50", "http://192.168.1.50/d.xml")
    }

    @Test fun rootDeviceAnnouncementsOfAKnownRendererStillPass() {
        val p = processor()
        read(p, "192.168.1.50", "http://192.168.1.50/d.xml")
        read(p, "192.168.1.50", "http://192.168.1.50/d.xml", nt = "upnp:rootdevice", usn = "uuid:1::upnp:rootdevice")
    }

    @Test fun avTransportAnnouncementsCountAsRendererRelated() {
        read(processor(), "192.168.1.50", "http://192.168.1.50/d.xml", nt = "urn:schemas-upnp-org:service:AVTransport:1")
    }

    @Test fun refusedLocationsAreDroppedUntilTheyExpire() {
        var now = 0L
        val refused = RejectedAnnouncements(ttlMs = 1_000, clock = { now })
        val p = processor(rejected = refused)
        refused.remember("http://192.168.1.50/d.xml")
        rejected { read(p, "192.168.1.50", "http://192.168.1.50/d.xml") }
        now = 1_001
        read(p, "192.168.1.50", "http://192.168.1.50/d.xml")
    }

    @Test fun aNewSearchStartsFromACleanSlate() {
        val p = processor(perSource = 1)
        read(p, "192.168.1.50", "http://192.168.1.50:1/d.xml")
        rejected { read(p, "192.168.1.50", "http://192.168.1.50:2/d.xml") }
        p.reset()
        read(p, "192.168.1.50", "http://192.168.1.50:2/d.xml")
    }

    @Test fun trackedHostsAreBoundedLeastRecentlyUsed() {
        val p = processor(perSource = 1, maxSources = 2)
        read(p, "192.168.1.50", "http://192.168.1.50:1/d.xml")
        read(p, "192.168.1.51", "http://192.168.1.51/d.xml")
        read(p, "192.168.1.52", "http://192.168.1.52/d.xml")
        // The first host was forgotten, so its budget starts over instead of the table growing without end.
        read(p, "192.168.1.50", "http://192.168.1.50:2/d.xml")
    }
}
