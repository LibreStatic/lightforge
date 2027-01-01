package com.librestatic.lightforge.core.model

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadParserTest {
    private fun parse(raw: String) = QrPayloadParser.parse(raw, null)

    @Test
    fun httpsUrlShowsDomainAndPath() {
        val url = parse("  https://Example.com/menu?table=4#top ") as QrPayload.Url
        assertEquals("url", url.type)
        assertEquals("example.com/menu", url.displayText)
        assertEquals("example.com", url.host)
        assertFalse(url.nonHttps)
        assertFalse(url.internationalizedHost)
        assertFalse(url.hasUserInfo)
        assertEquals("https://Example.com/menu?table=4#top", url.url)
    }

    @Test
    fun rootPathAndPortAreNotShown() {
        val url = parse("https://example.com:8443/") as QrPayload.Url
        assertEquals("example.com", url.displayText)
        assertEquals("example.com", url.host)
    }

    @Test
    fun plainHttpAndCustomSchemesAreFlagged() {
        assertTrue((parse("http://example.com") as QrPayload.Url).nonHttps)
        val app = parse("myapp://open/item") as QrPayload.Url
        assertTrue(app.nonHttps)
        assertEquals("myapp", app.scheme)
    }

    @Test
    fun homographHostIsFlagged() {
        val cyrillic = parse("https://аpple.com/login") as QrPayload.Url
        assertTrue(cyrillic.internationalizedHost)
        val punycode = parse("https://xn--pple-43d.com") as QrPayload.Url
        assertTrue(punycode.internationalizedHost)
    }

    @Test
    fun userInfoTrickIsFlaggedAndHostIsTheRealOne() {
        val url = parse("https://google.com@evil.example/path") as QrPayload.Url
        assertTrue(url.hasUserInfo)
        assertEquals("evil.example", url.host)
    }

    @Test
    fun bareWwwDomainBecomesHttpsUrl() {
        val url = parse("www.example.com/a") as QrPayload.Url
        assertEquals("www.example.com/a", url.raw)
        assertEquals("https://www.example.com/a", url.url)
        assertFalse(url.nonHttps)
    }

    @Test
    fun activeContentSchemesAreTextWithWarning() {
        val js = parse("javascript:alert(1)") as QrPayload.Text
        assertEquals("javascript", js.unsafeScheme)
        assertEquals("javascript", (parse("JavaScript:alert(1)") as QrPayload.Text).unsafeScheme)
        assertEquals("file", (parse("file:///etc/passwd") as QrPayload.Text).unsafeScheme)
        assertEquals("data", (parse("data:text/html;base64,AAAA") as QrPayload.Text).unsafeScheme)
    }

    @Test
    fun plainTextAndEmpty() {
        val text = parse("Table 4: soup") as QrPayload.Text
        assertNull(text.unsafeScheme)
        assertEquals("text", text.type)
        assertEquals(QrPayload.Text(""), parse("   "))
        assertEquals(QrPayload.Text("5449000000996"), QrPayloadParser.parse("5449000000996", "EAN_13"))
    }

    @Test
    fun malformedUrlFallsBackToText() {
        assertTrue(parse("https://") is QrPayload.Text)
        assertTrue(parse("http:// space.com") is QrPayload.Text)
    }

    @Test
    fun wifiWithEscapes() {
        val wifi = parse("WIFI:T:WPA;S:My\\;Net\\:5G;P:pa\\\\ss\\,word;H:true;;") as QrPayload.Wifi
        assertEquals("wifi", wifi.type)
        assertEquals("My;Net:5G", wifi.ssid)
        assertEquals("pa\\ss,word", wifi.password)
        assertEquals(QrWifiSecurity.Wpa, wifi.security)
        assertTrue(wifi.hidden)
    }

    @Test
    fun wifiOpenNetworkDropsPassword() {
        val wifi = parse("WIFI:T:nopass;S:Cafe;P:ignored;;") as QrPayload.Wifi
        assertEquals(QrWifiSecurity.Open, wifi.security)
        assertNull(wifi.password)
        assertFalse(wifi.hidden)
        assertEquals(QrWifiSecurity.Wep, (parse("WIFI:S:a;T:WEP;P:12345;;") as QrPayload.Wifi).security)
        assertEquals(QrWifiSecurity.Wpa3, (parse("WIFI:S:a;T:SAE;P:x;;") as QrPayload.Wifi).security)
    }

    @Test
    fun wifiPasswordMayContainColon() {
        assertEquals("a:b", (parse("WIFI:T:WPA;S:n;P:a:b;;") as QrPayload.Wifi).password)
    }

    @Test
    fun wifiWithoutSsidIsText() {
        assertTrue(parse("WIFI:T:WPA;P:secret;;") is QrPayload.Text)
        assertTrue(parse("WIFI:") is QrPayload.Text)
    }

    @Test
    fun vCardContact() {
        val card = parse(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Doe;Jane;;;\r\nFN:Jane Doe\r\nORG:Acme\\, Inc.;Sales\r\n" +
                "TITLE:CTO\r\nTEL;TYPE=CELL:+54 9 11 1234\r\nitem1.EMAIL:jane@acme.test\r\n" +
                "URL:https://acme.test\r\nADR:;;1 Main St;Springfield;;12345;US\r\nNOTE:long\r\n note\r\nEND:VCARD",
        ) as QrPayload.Contact
        assertEquals("contact", card.type)
        assertEquals("Jane Doe", card.name)
        assertEquals("Acme, Inc., Sales", card.organization)
        assertEquals("CTO", card.title)
        assertEquals(listOf("+54 9 11 1234"), card.phones)
        assertEquals(listOf("jane@acme.test"), card.emails)
        assertEquals(listOf("https://acme.test"), card.urls)
        assertEquals("1 Main St, Springfield, 12345, US", card.address)
    }

    @Test
    fun vCardNameFallsBackToStructuredName() {
        val card = parse("BEGIN:VCARD\nN:Doe;Jane;Q.;Dr.;\nEND:VCARD") as QrPayload.Contact
        assertEquals("Dr. Jane Q. Doe", card.name)
    }

    @Test
    fun emptyVCardIsText() {
        assertTrue(parse("BEGIN:VCARD\nVERSION:3.0\nEND:VCARD") is QrPayload.Text)
    }

    @Test
    fun meCard() {
        val card = parse("MECARD:N:Doe,John;TEL:123456;TEL:555;EMAIL:j@d.test;ORG:Acme;URL:https\\://d.test;ADR:1 Main St,Town;;") as QrPayload.Contact
        assertEquals("John Doe", card.name)
        assertEquals(listOf("123456", "555"), card.phones)
        assertEquals(listOf("j@d.test"), card.emails)
        assertEquals("Acme", card.organization)
        assertEquals(listOf("https://d.test"), card.urls)
        assertEquals("1 Main St, Town", card.address)
    }

    @Test
    fun escapedContactFields() {
        val card = parse("BEGIN:VCARD\nN:Last\\;Name;First;;;\nORG:Acme\\;Latam;Sales\nADR:;;Main\\; St;City;;;\nEND:VCARD") as QrPayload.Contact
        assertEquals("First Last;Name", card.name)
        assertEquals("Acme;Latam, Sales", card.organization)
        assertEquals("Main; St, City", card.address)
    }

    @Test
    fun phone() {
        assertEquals("+12345;42", (parse("tel:+12345;ext=42") as QrPayload.Phone).number)
        assertTrue(parse("tel:12345;phone-context=+1") is QrPayload.Text)
        val phone = parse("tel:+54 11 5555-1234") as QrPayload.Phone
        assertEquals("phone", phone.type)
        assertEquals("+54 11 5555-1234", phone.number)
        assertTrue(parse("tel:") is QrPayload.Text)
        assertTrue(parse("tel:abc") is QrPayload.Text)
    }

    @Test
    fun mailtoWithQuery() {
        val mail = parse("mailto:hi@example.com?subject=Hello%20there&body=A+B%0AC") as QrPayload.Email
        assertEquals("email", mail.type)
        assertEquals("hi@example.com", mail.address)
        assertEquals("Hello there", mail.subject)
        assertEquals("A+B\nC", mail.body)
        assertTrue(parse("mailto:") is QrPayload.Text)
        assertTrue(parse("mailto:not-an-address") is QrPayload.Text)
    }

    @Test
    fun percentEscapesUseUtf8AndPreservePlus() {
        val mail = parse(
            "mailto:hi@example.com?subject=Caf%C3%A9%20%2B%20t%C3%A9&body=L%C3%ADnea1%0AL%C3%ADnea2+extra",
        ) as QrPayload.Email
        assertEquals("Café + té", mail.subject)
        assertEquals("Línea1\nLínea2+extra", mail.body)
        val geo = parse("geo:-34.6037,-58.3816,25?q=Plaza%20de%20Mayo%2B1") as QrPayload.Geo
        assertEquals("Plaza de Mayo+1", geo.query)
        val invalid = parse("mailto:hi@example.com?subject=100%25%ZZ") as QrPayload.Email
        assertEquals("100%25%ZZ", invalid.subject)
    }

    @Test
    fun matmsgAndBareEmail() {
        val mail = parse("MATMSG:TO:a@b.test;SUB:Hi;BODY:Body\\;text;;") as QrPayload.Email
        assertEquals("a@b.test", mail.address)
        assertEquals("Hi", mail.subject)
        assertEquals("Body;text", mail.body)
        assertEquals("me@example.org", (parse("me@example.org") as QrPayload.Email).address)
        assertTrue(parse("not an@email") is QrPayload.Text)
    }

    @Test
    fun calendarEvent() {
        val event = parse(
            "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Launch\\, party\nDTSTART:20261109T180000Z\n" +
                "DTEND:20261109T200000Z\nLOCATION:HQ\nEND:VEVENT\nEND:VCALENDAR",
        ) as QrPayload.CalendarEvent
        assertEquals("calendar", event.type)
        assertEquals("Launch, party", event.summary)
        assertEquals(QrCalendarTime(LocalDateTime.of(2026, 11, 9, 18, 0), utc = true, allDay = false), event.start)
        assertEquals(LocalDateTime.of(2026, 11, 9, 20, 0), event.end?.local)
        assertEquals("HQ", event.location)
    }

    @Test
    fun calendarAllDayLocalAndInvalidDates() {
        val event = parse("BEGIN:VEVENT\nSUMMARY:Holiday\nDTSTART;VALUE=DATE:20261224\nDTEND:20261301T000000\nEND:VEVENT") as QrPayload.CalendarEvent
        assertTrue(event.start!!.allDay)
        assertNull(event.end)
        val local = parse("BEGIN:VEVENT\nDTSTART:20261109T093000\nEND:VEVENT") as QrPayload.CalendarEvent
        assertFalse(local.start!!.utc)
        assertTrue(parse("BEGIN:VEVENT\nEND:VEVENT") is QrPayload.Text)
        assertTrue(parse("BEGIN:VCALENDAR\nBEGIN:VTODO\nSUMMARY:x\nEND:VTODO\nEND:VCALENDAR") is QrPayload.Text)
    }

    @Test
    fun calendarReadsOnlyDirectPropertiesOfFirstEvent() {
        val event = parse(
            "BEGIN:VCALENDAR\n" +
                "BEGIN:VTIMEZONE\nTZID:America/New_York\nBEGIN:STANDARD\nDTSTART:20261101T020000\n" +
                "TZOFFSETFROM:-0400\nTZOFFSETTO:-0500\nEND:STANDARD\nEND:VTIMEZONE\n" +
                "BEGIN:VEVENT\nBEGIN:VALARM\nACTION:DISPLAY\nSUMMARY:Reminder\n" +
                "DESCRIPTION:Alarm\\, description\nLOCATION:Alarm room\nTRIGGER:-PT15M\nEND:VALARM\n" +
                "SUMMARY:Launch\\, party\nDTSTART:20261109T180000Z\nLOCATION:HQ\n" +
                "DESCRIPTION:Main\\, event\nEND:VEVENT\n" +
                "BEGIN:VEVENT\nSUMMARY:Other\nDTSTART:20261201T090000Z\nDTEND:20261201T100000Z\n" +
                "LOCATION:Elsewhere\nEND:VEVENT\nEND:VCALENDAR",
        ) as QrPayload.CalendarEvent
        assertEquals("Launch, party", event.summary)
        assertEquals(QrCalendarTime(LocalDateTime.of(2026, 11, 9, 18, 0), utc = true, allDay = false), event.start)
        assertEquals("HQ", event.location)
        assertEquals("Main, event", event.description)
        assertNull(event.end)
    }

    @Test
    fun calendarTimeZonesConvertToUtc() {
        val winter = parse(
            "BEGIN:VEVENT\nSUMMARY:Call\nDTSTART;TZID=America/New_York:20261109T090000\n" +
                "DTEND;TZID=\"America/New_York\":20261109T103000\nEND:VEVENT",
        ) as QrPayload.CalendarEvent
        assertEquals(QrCalendarTime(LocalDateTime.of(2026, 11, 9, 14, 0), utc = true, allDay = false), winter.start)
        assertEquals(QrCalendarTime(LocalDateTime.of(2026, 11, 9, 15, 30), utc = true, allDay = false), winter.end)
        val summer = parse(
            "BEGIN:VEVENT\nSUMMARY:Feria\nDTSTART;TZID=Europe/Madrid:20260715T120000\nEND:VEVENT",
        ) as QrPayload.CalendarEvent
        assertEquals(QrCalendarTime(LocalDateTime.of(2026, 7, 15, 10, 0), utc = true, allDay = false), summer.start)
        val invalid = parse(
            "BEGIN:VEVENT\nSUMMARY:Bad date\nDTSTART;TZID=America/New_York:20261301T000000\nEND:VEVENT",
        ) as QrPayload.CalendarEvent
        assertNull(invalid.start)
    }

    @Test
    fun calendarUnsupportedZoneFallsBackToText() {
        val start = "BEGIN:VEVENT\nSUMMARY:Call\nDTSTART;TZID=Mars/Olympus:20261109T090000\nEND:VEVENT"
        assertEquals(QrPayload.Text(start), parse(start))
        val end = "BEGIN:VEVENT\nSUMMARY:Call\nDTSTART:20261109T090000Z\n" +
            "DTEND;TZID=Mars/Olympus:20261109T100000\nEND:VEVENT"
        assertEquals(QrPayload.Text(end), parse(end))
    }

    @Test
    fun geo() {
        val geo = parse("geo:-34.6037,-58.3816,25?q=Obelisco") as QrPayload.Geo
        assertEquals("geo", geo.type)
        assertEquals(-34.6037, geo.latitude, 0.0)
        assertEquals(-58.3816, geo.longitude, 0.0)
        assertEquals("Obelisco", geo.query)
        assertTrue(parse("geo:91,0") is QrPayload.Text)
        assertTrue(parse("geo:12") is QrPayload.Text)
        assertTrue(parse("geo:a,b") is QrPayload.Text)
        assertTrue(parse("geo:NaN,0") is QrPayload.Text)
    }

    @Test
    fun typeKeysAreStable() {
        assertEquals(
            listOf("url", "wifi", "contact", "phone", "email", "calendar", "geo", "text"),
            listOf(
                QrPayload.TypeUrl, QrPayload.TypeWifi, QrPayload.TypeContact, QrPayload.TypePhone,
                QrPayload.TypeEmail, QrPayload.TypeCalendar, QrPayload.TypeGeo, QrPayload.TypeText,
            ),
        )
    }
}
