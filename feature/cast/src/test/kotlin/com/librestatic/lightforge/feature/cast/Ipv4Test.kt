package com.librestatic.lightforge.feature.cast

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ipv4Test {
    @Test fun parsesStrictDottedQuads() {
        assertEquals(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 5)), Ipv4.parse("10.0.0.5"))
        assertEquals(InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1)), Ipv4.parse("255.255.255.255"))
        assertEquals(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)), Ipv4.parse("0.0.0.0"))
    }

    @Test fun refusesEverythingElseWithoutResolving() {
        for (host in listOf(
            null, "", "10", "10.1", "10.0.1", "1.2.3.4.5", "1.2.3.", ".1.2.3", "1..2.3", "01.2.3.4", "1.2.3.04",
            "256.1.1.1", "1.2.3.-4", "+1.2.3.4", " 1.2.3.4", "1.2.3.4 ", "a.b.c.d", "0x7f.0.0.1", "1.2.3.4a",
            "\uFF11.2.3.4", "localhost", "tv.local", "::1", "2130706433", "1.2.3.1000",
        )) {
            assertNull("accepted '$host'", Ipv4.parse(host))
        }
    }

    @Test fun lanLocationsNeedARealAddress() {
        assertTrue(DeviceList.isLanLocation("http://192.168.1.5:80/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://192.168.1/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://10.1/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://1.2.3.4.5/d.xml"))
        assertFalse(DeviceList.isLanLocation("http://8.8.8.8/d.xml"))
    }

    @Test fun announcedLocationsAreChecked() {
        val phone = InetAddress.getByName("192.168.1.20")
        val tv = InetAddress.getByName("192.168.1.50")
        assertTrue(LocationPolicy.isAcceptable("http://192.168.1.50/d.xml", tv, phone, 24))
        assertFalse(LocationPolicy.isAcceptable("http://192.168.1.50.7/d.xml", tv, phone, 24))
        assertFalse(LocationPolicy.isAcceptable("http://192.168.1/d.xml", tv, phone, 24))
    }
}
