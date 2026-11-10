package com.librestatic.lightforge.feature.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class DeviceDescriptionParserTest {
    private fun desc(urlBase: String = "", extra: String = "", services: String = DEFAULT_SERVICES) =
        """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">$urlBase
<device><friendlyName>Living Room TV</friendlyName><manufacturer>Acme</manufacturer>
<modelName>X1</modelName><UDN>uuid:1234</UDN>$extra
<serviceList>$services</serviceList></device></root>"""

    @Test fun relativeUrlsResolveAgainstLocation() {
        val d = DeviceDescriptionParser.parse(desc(), "http://10.0.0.5:8080/dmr/desc.xml")
        assertEquals("Living Room TV", d.friendlyName)
        assertEquals("uuid:1234", d.udn)
        assertEquals("Acme", d.manufacturer)
        assertEquals("X1", d.modelName)
        assertEquals("http://10.0.0.5:8080/AVT/control", d.avTransport.controlUrl)
        assertEquals("http://10.0.0.5:8080/AVT/event", d.avTransport.eventSubUrl)
        assertEquals("http://10.0.0.5:8080/RC/control", d.renderingControl!!.controlUrl)
    }

    @Test fun urlBaseWins() {
        val d = DeviceDescriptionParser.parse(desc("<URLBase>http://192.168.1.9:7000/</URLBase>"), "http://10.0.0.5/d.xml")
        assertEquals("http://192.168.1.9:7000/AVT/control", d.avTransport.controlUrl)
    }

    @Test fun absoluteUrlsKept() {
        val s = "<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>" +
            "<controlURL>http://other:1/c</controlURL></service>"
        val d = DeviceDescriptionParser.parse(desc(services = s), "http://10.0.0.5/d.xml")
        assertEquals("http://other:1/c", d.avTransport.controlUrl)
        assertNull(d.avTransport.eventSubUrl)
        assertNull(d.renderingControl)
    }

    @Test fun rejectsMissingAvTransport() {
        val s = "<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/c</controlURL></service>"
        try {
            DeviceDescriptionParser.parse(desc(services = s), "http://h/d.xml")
            fail()
        } catch (_: DeviceDescriptionException) {
        }
    }

    @Test fun rejectsXxe() {
        val xml = """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]>
<root><device><friendlyName>&x;</friendlyName><UDN>uuid:1</UDN></device></root>"""
        try {
            DeviceDescriptionParser.parse(xml, "http://h/d.xml")
            fail()
        } catch (_: DeviceDescriptionException) {
        }
    }

    @Test fun rejectsMalformed() {
        try {
            DeviceDescriptionParser.parse("<root><device>", "http://h/d.xml")
            fail()
        } catch (_: DeviceDescriptionException) {
        }
    }

    companion object {
        const val DEFAULT_SERVICES =
            "<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>" +
                "<controlURL>/AVT/control</controlURL><eventSubURL>/AVT/event</eventSubURL></service>" +
                "<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>" +
                "<controlURL>/RC/control</controlURL><eventSubURL>/RC/event</eventSubURL></service>"
    }
}
