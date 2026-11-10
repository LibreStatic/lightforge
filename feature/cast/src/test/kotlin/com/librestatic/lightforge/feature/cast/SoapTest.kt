package com.librestatic.lightforge.feature.cast

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SoapTest {
    @Test fun setUriEscapesMetadata() {
        val meta = DidlLite.build("A & <B>", "http://h:1/t/x.mp4?a=1&b=2", "video/mp4", CastKind.Video)
        val req = SoapBuilder.setAvTransportUri("http://h:1/t/x.mp4", meta)
        assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"", req.soapActionHeader)
        assertTrue(req.body.contains("<CurrentURIMetaData>&lt;DIDL-Lite"))
        assertFalse(req.body.contains("<DIDL-Lite"))
        assertTrue(req.body.contains("A &amp;amp; &amp;lt;B&amp;gt;"))
        assertTrue(req.body.contains("DLNA.ORG_OP=01;DLNA.ORG_CI=0"))
        // the whole envelope must be well-formed
        SecureXml.parse(req.body)
    }

    @Test fun imageProtocolInfo() {
        val meta = DidlLite.build("p", "http://h/p.jpg", "image/jpeg", CastKind.Image)
        assertTrue(meta.contains("http-get:*:image/jpeg:DLNA.ORG_OP=00"))
        assertTrue(meta.contains("object.item.imageItem"))
    }

    @Test fun actionBodies() {
        assertTrue(SoapBuilder.play().body.contains("<Speed>1</Speed>"))
        val seek = SoapBuilder.seek(3_723_000)
        assertTrue(seek.body.contains("<Unit>REL_TIME</Unit><Target>1:02:03</Target>"))
        assertEquals("\"urn:schemas-upnp-org:service:RenderingControl:1#SetVolume\"", SoapBuilder.setVolume(500).soapActionHeader)
        assertTrue(SoapBuilder.setVolume(500).body.contains("<DesiredVolume>100</DesiredVolume>"))
        assertTrue(SoapBuilder.getVolume().body.contains("<Channel>Master</Channel>"))
    }

    @Test fun timeFormatAndParse() {
        assertEquals("0:00:00", DlnaTime.format(-5))
        assertEquals("10:00:59", DlnaTime.format(36_059_999))
        assertEquals(3_723_000L, DlnaTime.parse("1:02:03"))
        assertEquals(3_723_500L, DlnaTime.parse("01:02:03.5"))
        assertEquals(3_723_042L, DlnaTime.parse("1:02:03.042"))
        assertEquals(-1000L, DlnaTime.parse("-0:00:01"))
        assertEquals(5000L, DlnaTime.parse("0:00:05.0/2"))
        assertNull(DlnaTime.parse("NOT_IMPLEMENTED"))
        assertNull(DlnaTime.parse("1:99:00"))
        assertNull(DlnaTime.parse(null))
    }

    private fun envelope(inner: String) =
        "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>$inner</s:Body></s:Envelope>"

    @Test fun parsesPositionAndTransport() {
        val body = envelope(
            "<u:GetPositionInfoResponse xmlns:u=\"urn:x\"><Track>1</Track><TrackDuration>0:03:00</TrackDuration>" +
                "<TrackURI>http://h/x</TrackURI><RelTime>0:01:30</RelTime></u:GetPositionInfoResponse>",
        )
        val info = SoapParser.positionInfo(SoapParser.parseResponse(200, body, "GetPositionInfo"))
        assertEquals(180_000L, info.durationMs)
        assertEquals(90_000L, info.positionMs)
        val t = envelope("<u:GetTransportInfoResponse xmlns:u=\"urn:x\"><CurrentTransportState>Playing</CurrentTransportState></u:GetTransportInfoResponse>")
        assertEquals("PLAYING", SoapParser.transportInfo(SoapParser.parseResponse(200, t, "GetTransportInfo")).state)
    }

    @Test fun parsesFault() {
        val body = envelope(
            "<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>" +
                "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>714</errorCode>" +
                "<errorDescription>Illegal MIME-type</errorDescription></UPnPError></detail></s:Fault>",
        )
        try {
            SoapParser.parseResponse(500, body, "SetAVTransportURI")
            fail()
        } catch (e: DlnaException.Fault) {
            assertEquals(714, e.errorCode)
            assertEquals("Illegal MIME-type", e.description)
            assertEquals(500, e.httpStatus)
        }
    }

    @Test fun malformedAndHttpErrors() {
        try {
            SoapParser.parseResponse(200, "<nope", "Play")
            fail()
        } catch (_: DlnaException.Protocol) {
        }
        try {
            SoapParser.parseResponse(404, "not found", "Play")
            fail()
        } catch (e: DlnaException.Fault) {
            assertNull(e.errorCode)
        }
    }

    @Test fun clientUsesControlUrlsAndMapsNetworkErrors() = runBlocking {
        val device = DeviceDescriptionParser.parse(
            "<root xmlns=\"urn:schemas-upnp-org:device-1-0\"><device><UDN>uuid:1</UDN><serviceList>" +
                DeviceDescriptionParserTest.DEFAULT_SERVICES + "</serviceList></device></root>",
            "http://h:9/d.xml",
        )
        val calls = mutableListOf<Triple<String, Map<String, String>, String>>()
        val ok = envelope("<u:GetVolumeResponse xmlns:u=\"urn:x\"><CurrentVolume>42</CurrentVolume></u:GetVolumeResponse>")
        val client = DlnaClient(device, object : HttpTransport {
            override fun post(url: String, headers: Map<String, String>, body: String): HttpResponse {
                calls += Triple(url, headers, body)
                return HttpResponse(200, ok)
            }
        })
        assertEquals(42, client.getVolume())
        assertEquals("http://h:9/RC/control", calls.single().first)
        assertTrue(calls.single().second["SOAPACTION"]!!.contains("#GetVolume"))
        val broken = DlnaClient(device, object : HttpTransport {
            override fun post(url: String, headers: Map<String, String>, body: String): HttpResponse =
                throw java.io.IOException("down")
        })
        try {
            broken.play()
            fail()
        } catch (_: DlnaException.Network) {
        }
    }
}
