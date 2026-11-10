package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WifiNetworkAddressFactoryTest {
    private val wifiAddress = InetAddress.getByName("192.168.1.20")

    @Test fun onlyTheWifiInterfaceAndAddressAreUsable() {
        val filter = WifiInterfaceFilter("wlan0", wifiAddress)
        assertTrue(filter.isUsableInterface("wlan0", up = true, loopback = false))
        assertFalse(filter.isUsableInterface("rmnet_data0", up = true, loopback = false))
        assertFalse(filter.isUsableInterface("tun0", up = true, loopback = false))
        assertFalse(filter.isUsableInterface("lo", up = true, loopback = true))
        assertFalse(filter.isUsableInterface("wlan0", up = false, loopback = false))
        assertTrue(filter.isUsableAddress("wlan0", wifiAddress))
        assertFalse(filter.isUsableAddress("wlan0", InetAddress.getByName("192.168.1.21")))
        assertFalse(filter.isUsableAddress("wlan0", InetAddress.getByName("fe80::1")))
        assertFalse(filter.isUsableAddress("rmnet_data0", wifiAddress))
    }

    @Test fun unknownInterfaceNameFallsBackToTheAddress() {
        val filter = WifiInterfaceFilter(null, wifiAddress)
        assertTrue(filter.isUsableInterface("anything", up = true, loopback = false))
        assertTrue(filter.isUsableAddress("anything", wifiAddress))
        assertFalse(filter.isUsableAddress("anything", InetAddress.getByName("10.0.0.1")))
    }

    @Test fun factoryBindsNothingWhenTheWifiLinkIsNotOnThisMachine() {
        val wifi = WifiState.Connected(InetAddress.getByName("192.0.2.77") as Inet4Address, "wlan-does-not-exist", null, 24)
        // jUPnP refuses to start with nothing to bind to, which the engine reports as an unusable network.
        try {
            WifiNetworkAddressFactory.create(wifi)
            fail("expected NoNetworkException")
        } catch (_: org.jupnp.transport.spi.NoNetworkException) {
        }
    }

    @Test fun factoryNeverBindsLoopbackOrOtherInterfaces() {
        // Whatever this machine has, asking for a Wi-Fi link named like a real non-loopback interface
        // with an address it does not own must still bind nothing.
        val real = NetworkInterface.getNetworkInterfaces().toList().firstOrNull { !it.isLoopback && it.isUp }
        val name = real?.name ?: "eth0"
        val wifi = WifiState.Connected(InetAddress.getByName("192.0.2.78") as Inet4Address, name, null, 24)
        try {
            WifiNetworkAddressFactory.create(wifi)
            fail("expected NoNetworkException")
        } catch (_: org.jupnp.transport.spi.NoNetworkException) {
        }
    }

    @Test fun factoryBindsTheWifiAddressOnItsInterface() {
        val real = NetworkInterface.getNetworkInterfaces().toList().firstOrNull { nif ->
            !nif.isLoopback && nif.isUp && nif.inetAddresses.toList().any { it is Inet4Address }
        } ?: return // no non-loopback IPv4 interface on this machine
        val address = real.inetAddresses.toList().first { it is Inet4Address } as Inet4Address
        val factory = WifiNetworkAddressFactory.create(WifiState.Connected(address, real.name, null, 24))
        assertEquals(listOf<InetAddress>(address), factory.bindAddresses.asSequence().toList())
        assertEquals(listOf(real.name), factory.networkInterfaces.asSequence().map { it.name }.toList())
    }
}
