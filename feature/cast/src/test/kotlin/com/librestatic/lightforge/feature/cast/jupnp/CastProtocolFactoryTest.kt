package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertTrue
import org.junit.Test
import org.jupnp.protocol.async.ReceivingNotification
import org.jupnp.protocol.async.ReceivingSearchResponse

/** What a TV sends has to survive both the datagram checks and jUPnP's own filter. */
class CastProtocolFactoryTest {
    private val phone = InetAddress.getByName("192.168.1.20") as Inet4Address
    private val tv = InetAddress.getByName("192.168.1.30")
    private val config = CastUpnpConfiguration(WifiState.Connected(phone, "wlan0", null, 24))
    private val service = CastUpnpService(config)
    private val factory = CastProtocolFactory(service)

    private fun receive(vararg lines: String) = lines.joinToString("\r\n", postfix = "\r\n\r\n").toByteArray().let {
        factory.createReceivingAsync(config.datagramProcessor.read(phone, DatagramPacket(it, it.size, tv, 36033)))
    }

    @Test fun followsTheAnswerToAMediaRendererSearch() {
        val protocol = receive(
            "HTTP/1.1 200 OK",
            "CACHE-CONTROL: max-age=1800",
            "EXT: ",
            "LOCATION: http://192.168.1.30:9197/dmr",
            "SERVER: Samsung-Linux/4.1, UPnP/1.0, Samsung_UPnP_SDK/1.0",
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1",
            "USN: uuid:00000000-0000-4000-8000-000000000001::urn:schemas-upnp-org:device:MediaRenderer:1",
            "Content-Length: 0",
        )
        assertTrue("$protocol", protocol is ReceivingSearchResponse)
    }

    @Test fun followsAnAnnouncementOfTheRendererItself() {
        val protocol = receive(
            "NOTIFY * HTTP/1.1",
            "HOST: 239.255.255.250:1900",
            "CACHE-CONTROL: max-age=1800",
            "LOCATION: http://192.168.1.30:9197/dmr",
            "NT: urn:schemas-upnp-org:device:MediaRenderer:1",
            "NTS: ssdp:alive",
            "USN: uuid:00000000-0000-4000-8000-000000000001::urn:schemas-upnp-org:device:MediaRenderer:1",
        )
        assertTrue("$protocol", protocol is ReceivingNotification)
    }
}
