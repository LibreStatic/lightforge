package com.librestatic.lightforge.feature.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DescriptorGuardTest {
    private val location = "http://10.0.0.5/d.xml"

    private fun desc(urlBase: String = "", services: String = DEFAULT_SERVICES) =
        """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">$urlBase
<device><friendlyName>Living Room TV</friendlyName><UDN>uuid:1234</UDN>
<serviceList>$services</serviceList></device></root>"""

    private fun rejected(block: () -> Unit) {
        try {
            block()
            fail("expected rejection")
        } catch (_: DescriptorException) {
        }
    }

    private fun service(tag: String, url: String) =
        "<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><$tag>$url</$tag></service>"

    @Test fun acceptsRelativeAndSameHostDescriptions() {
        DescriptorGuard.inspect(desc(), location)
        DescriptorGuard.inspect(desc(urlBase = "<URLBase>http://10.0.0.5:7000/</URLBase>"), location)
        DescriptorGuard.inspect(desc(services = service("controlURL", "http://10.0.0.5:1/c")), location)
    }

    @Test fun rejectsServiceUrlsOffTheRenderersHost() {
        for (url in listOf(
            "https://10.0.0.5/c",
            "http://127.0.0.1:80/c",
            "http://10.0.0.99/c",
            "file:///etc/passwd",
            "http://user@10.0.0.5/c",
            "//10.0.0.99/c",
        )) {
            for (tag in listOf("controlURL", "eventSubURL", "SCPDURL")) {
                rejected { DescriptorGuard.inspect(desc(services = service(tag, url)), location) }
            }
        }
    }

    @Test fun urlBaseTrickIsRejected() {
        rejected { DescriptorGuard.inspect(desc(urlBase = "<URLBase>http://10.0.0.99/</URLBase>"), location) }
        rejected { DescriptorGuard.inspect(desc(urlBase = "<URLBase>https://10.0.0.5/</URLBase>"), location) }
        rejected { DescriptorGuard.inspect(desc(urlBase = "<URLBase>http://127.0.0.1/</URLBase>"), location) }
    }

    @Test fun rejectsDeeplyNestedXml() {
        val deep = "<a>".repeat(100_000) + "</a>".repeat(100_000)
        rejected { DescriptorGuard.inspect(deep, location) }
        rejected { DescriptorGuard.parse(deep) }
        // Self-closing siblings and shallow documents are fine.
        DescriptorGuard.parse("<a>" + "<b/>".repeat(1000) + "</a>")
        DescriptorGuard.parse("<a>".repeat(60) + "</a>".repeat(60))
        rejected { DescriptorGuard.parse("<a>".repeat(65) + "</a>".repeat(65)) }
    }

    @Test fun depthScanIgnoresCommentsAndCdata() {
        DescriptorGuard.parse("<a><!-- <b><b><b> --><![CDATA[<c><c>]]></a>")
    }

    @Test fun rejectsDoctypeAndEntities() {
        val xxe = """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]>
<root><device><friendlyName>&x;</friendlyName><UDN>uuid:1</UDN></device></root>"""
        rejected { DescriptorGuard.inspect(xxe, location) }
        rejected { DescriptorGuard.inspect("<!doctype r><r/>", location) }
        rejected { DescriptorGuard.inspect("<r><!ENTITY a 'b'></r>", location) }
    }

    @Test fun rejectsMalformedDescriptions() {
        rejected { DescriptorGuard.inspect("<root><device>", location) }
    }

    @Test fun nonXmlBodiesAndSoapEnvelopesPass() {
        DescriptorGuard.inspect("", location)
        DescriptorGuard.inspect("plain text", location)
        DescriptorGuard.inspect(
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
                "<u:PlayResponse xmlns:u=\"urn:x\"/></s:Body></s:Envelope>",
            location,
        )
    }

    @Test fun leadingGarbageIsRefusedBeforeAnyParserCouldSkipIt() {
        val deep = "<a>".repeat(100_000) + "</a>".repeat(100_000)
        // jUPnP's recovering binder finds "<?xml" past junk; the guard must not take the junk as "not XML".
        rejected { DescriptorGuard.inspect("x<?xml version=\"1.0\"?>$deep", location) }
        rejected { DescriptorGuard.inspect("junk\n<root/>", location) }
        rejected { DescriptorGuard.inspect("\u200B<root/>", location)  }
        rejected { DescriptorGuard.inspect("x" + desc(urlBase = "<URLBase>http://10.0.0.99/</URLBase>"), location) }
        // Whitespace in front is normal.
        DescriptorGuard.inspect("\r\n  \t<root><device/></root>", location)
    }

    @Test fun aByteOrderMarkIsNotAWayAround() {
        val bom = "\uFEFF"
        val deep = "<a>".repeat(100_000) + "</a>".repeat(100_000)
        DescriptorGuard.inspect(bom + desc(), location)
        rejected { DescriptorGuard.inspect(bom + deep, location) }
        rejected { DescriptorGuard.inspect(bom + bom + desc(), location) }
        rejected { DescriptorGuard.inspect(bom + "x" + desc(), location) }
        rejected { DescriptorGuard.inspect(bom + desc(urlBase = "<URLBase>http://10.0.0.99/</URLBase>"), location) }
        rejected { DescriptorGuard.inspect(bom + desc(services = service("controlURL", "http://127.0.0.1/c")), location) }
    }

    @Test fun quotedAttributeValuesDoNotHideOpenTags() {
        // `/>` inside a quoted value does not self-close the tag, and `>` does not end it.
        rejected { DescriptorGuard.parse("<r>" + "<a x=\"/>\">".repeat(100) + "</a>".repeat(100) + "</r>") }
        rejected { DescriptorGuard.parse("<r>" + "<a x='/>'>".repeat(100) + "</a>".repeat(100) + "</r>") }
        rejected { DescriptorGuard.parse("<r>" + "<a x=\">\">".repeat(100) + "</a>".repeat(100) + "</r>") }
        // A genuinely self-closing tag with a quoted value stays free, and an apostrophe in a double-quoted value is text.
        DescriptorGuard.parse("<r>" + "<a x=\"it's\"/>".repeat(1000) + "</r>")
    }

    @Test fun closingTagsCannotBuyDepthBudget() {
        rejected { DescriptorGuard.checkDepth("</a>".repeat(1_000_000) + "<a>".repeat(100_000)) }
    }

    @Test fun unterminatedConstructsAreRefusedNotSkipped() {
        val deep = "<a>".repeat(100_000)
        rejected { DescriptorGuard.checkDepth("<a x=\"" + deep) }
        rejected { DescriptorGuard.checkDepth("<!-- " + deep) }
        rejected { DescriptorGuard.checkDepth("<![CDATA[" + deep) }
        rejected { DescriptorGuard.checkDepth("<?pi " + deep) }
        rejected { DescriptorGuard.checkDepth("<a") }
    }

    @Test fun sameHostHttpRules() {
        assertTrue(DescriptorGuard.sameHostHttp("http://10.0.0.5:99/x", location))
        assertFalse(DescriptorGuard.sameHostHttp("https://10.0.0.5/x", location))
        assertFalse(DescriptorGuard.sameHostHttp("http://10.0.0.6/x", location))
        assertFalse(DescriptorGuard.sameHostHttp("http://a@10.0.0.5/x", location))
        assertEquals("http://10.0.0.5/AVT/c", DescriptorGuard.resolve(location, location, "/AVT/c"))
    }

    companion object {
        const val DEFAULT_SERVICES =
            "<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>" +
                "<SCPDURL>/AVT/scpd.xml</SCPDURL><controlURL>/AVT/control</controlURL><eventSubURL>/AVT/event</eventSubURL></service>"
    }
}
