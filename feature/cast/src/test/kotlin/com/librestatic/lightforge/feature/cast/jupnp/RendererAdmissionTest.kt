package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RendererAdmissionTest {
    private val phone = InetAddress.getByName("192.168.1.20") as Inet4Address
    private val wifi = WifiState.Connected(phone, "wlan0", null, 24)
    private val admission = RendererAdmission(wifi)

    private fun verdict(
        descriptor: String = "http://192.168.1.50:8080/d.xml",
        urlBase: String = "",
        services: String = RemoteDevices.services(),
        discoveredOn: String? = "192.168.1.20",
        count: Int = 0,
        already: Boolean = false,
    ): Admission {
        val device = RemoteDevices.device(descriptor, discoveredOn, urlBase = urlBase, services = services)
        return admission.check(RendererAdmission.candidateOf(device), count, already)
    }

    private fun assertRejected(v: Admission) = assertTrue("expected rejection, got $v", v is Admission.Rejected)

    @Test fun acceptsARendererOnTheSubnetWithRelativeUrls() {
        assertEquals(Admission.Accepted, verdict())
    }

    @Test fun acceptsAbsoluteUrlsOnTheSameHostAndPort() {
        assertEquals(
            Admission.Accepted,
            verdict(services = RemoteDevices.services(avControl = "http://192.168.1.50:1234/c", avEvent = "http://192.168.1.50/e")),
        )
    }

    @Test fun rejectsAbsoluteControlUrlsOnOtherHostsOrSchemes() {
        for (control in listOf("https://192.168.1.50/c", "http://127.0.0.1/c", "http://192.168.1.99/c", "http://8.8.8.8/c")) {
            assertRejected(verdict(services = RemoteDevices.services(avControl = control)))
        }
    }

    @Test fun rejectsEventUrlsOnOtherHosts() {
        assertRejected(verdict(services = RemoteDevices.services(avEvent = "http://192.168.1.99/e")))
    }

    @Test fun rejectsAUrlBaseTrick() {
        assertRejected(verdict(urlBase = "<URLBase>http://192.168.1.99/</URLBase>"))
        assertRejected(verdict(urlBase = "<URLBase>http://127.0.0.1:8080/</URLBase>"))
        assertRejected(verdict(urlBase = "<URLBase>https://192.168.1.50/</URLBase>"))
    }

    @Test fun rejectsDescriptorsOffTheSubnetOrNotPlainHttpIpv4() {
        assertRejected(verdict(descriptor = "http://10.0.0.5/d.xml"))
        assertRejected(verdict(descriptor = "http://8.8.8.8/d.xml"))
        assertRejected(verdict(descriptor = "http://127.0.0.1/d.xml"))
        assertRejected(verdict(descriptor = "https://192.168.1.50/d.xml"))
        assertRejected(verdict(descriptor = "http://tv.local/d.xml"))
        // The phone itself is not a renderer.
        assertRejected(verdict(descriptor = "http://192.168.1.20/d.xml"))
    }

    @Test fun rejectsDescriptorHostsThatAreNotStrictDottedQuads() {
        // Anything but four octets would go through name resolution on the default network.
        for (host in listOf("192.168.1", "192.168.1.50.5", "192.168.001.050", "0xC0.168.1.50", "3232235826")) {
            assertRejected(verdict(descriptor = "http://$host/d.xml"))
        }
    }

    @Test fun rejectsDevicesDiscoveredOnAnotherNetwork() {
        assertRejected(verdict(discoveredOn = "10.1.2.3"))
    }

    @Test fun rejectsDevicesWithoutAvTransport() {
        val onlyRc = "<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>" +
            "<serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId><SCPDURL>/s</SCPDURL>" +
            "<controlURL>/c</controlURL><eventSubURL>/e</eventSubURL></service>"
        assertRejected(verdict(services = onlyRc))
    }

    @Test fun capsTheNumberOfDevices() {
        assertEquals(Admission.Accepted, verdict(count = 63))
        assertRejected(verdict(count = RendererAdmission.MAX_DEVICES))
        // A device that is already listed can still refresh when the list is full.
        assertEquals(Admission.Accepted, verdict(count = RendererAdmission.MAX_DEVICES, already = true))
    }
}
