package com.librestatic.lightforge.feature.viewer.qr

import com.librestatic.lightforge.core.model.QrPayload
import com.librestatic.lightforge.core.model.QrPayloadParser
import com.librestatic.lightforge.core.model.QrWifiSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class QrPresentationTest {
    private fun parse(raw: String) = QrPayloadParser.parse(raw)

    @Test
    fun urlChipShowsDomainAndPathOnly() {
        val chip = qrChipText(parse("https://user:pw@example.com/menu/today?utm=1#top"))
        assertEquals(QrChipText.Verbatim("example.com/menu/today"), chip)
    }

    @Test
    fun wifiContactAndEventChipsUseActionWording() {
        assertEquals(QrChipText.ConnectWifi("Cafe"), qrChipText(parse("WIFI:T:WPA;S:Cafe;P:secret;;")))
        assertEquals(QrChipText.AddContact, qrChipText(parse("BEGIN:VCARD\nVERSION:3.0\nFN:Ana\nTEL:+34123456\nEND:VCARD")))
        assertEquals(QrChipText.AddEvent, qrChipText(parse("BEGIN:VEVENT\nSUMMARY:Party\nDTSTART:20261224T200000\nEND:VEVENT")))
    }

    @Test
    fun phoneEmailAndGeoChipsShowTheValue() {
        assertEquals(QrChipText.Verbatim("+34123456"), qrChipText(parse("tel:+34123456")))
        assertEquals(QrChipText.Verbatim("a@b.com"), qrChipText(parse("mailto:a@b.com")))
        assertEquals(QrChipText.Verbatim("40.41680, -3.70380"), qrChipText(parse("geo:40.4168,-3.7038")))
    }

    @Test
    fun longTextIsFlattenedAndTruncated() {
        val chip = qrChipText(parse("first line\nsecond line that keeps going and going well past the limit")) as QrChipText.Verbatim
        assertEquals(QrChipMaxChars, chip.text.length)
        assertTrue(chip.text.startsWith("first line second line"))
        assertTrue(chip.text.endsWith("…"))
        assertEquals("ab…", ellipsize("ab😀cd", 4))
        assertEquals("short", ellipsize("  short \n", QrChipMaxChars))
    }

    @Test
    fun urlOffersOpenCopyShare() {
        assertEquals(listOf(QrAction.Open, QrAction.Copy, QrAction.Share), qrActions(parse("https://example.com")))
    }

    @Test
    fun scriptSchemeTextCanOnlyBeCopied() {
        val payload = parse("javascript:alert(1)")
        assertEquals(listOf(QrAction.Copy), qrActions(payload))
        assertEquals(listOf(QrWarning.UnsafeScheme), qrWarnings(payload))
    }

    @Test
    fun plainTextCanBeCopiedOrShared() {
        assertEquals(listOf(QrAction.Copy, QrAction.Share), qrActions(parse("hello there")))
    }

    @Test
    fun wifiOffersConnectAndPasswordCopy() {
        assertEquals(
            listOf(QrAction.ConnectWifi, QrAction.CopyPassword),
            qrActions(parse("WIFI:T:WPA;S:Cafe;P:secret;;")),
        )
        assertEquals(listOf(QrAction.ConnectWifi), qrActions(parse("WIFI:T:nopass;S:Open;;")))
    }

    @Test
    fun wepWifiCannotBeSuggestedSoOnlyThePasswordIsOffered() {
        val wifi = parse("WIFI:T:WEP;S:Old;P:12345;;") as QrPayload.Wifi
        assertEquals(QrWifiSecurity.Wep, wifi.security)
        assertEquals(listOf(QrAction.CopyPassword), qrActions(wifi))
        assertEquals(listOf(QrAction.Copy), qrActions(parse("WIFI:T:WEP;S:Old;;")))
    }

    @Test
    fun typedPayloadsOfferTheirNativeAction() {
        assertEquals(QrAction.AddContact, qrActions(parse("BEGIN:VCARD\nFN:Ana\nTEL:123456\nEND:VCARD")).first())
        assertEquals(QrAction.Call, qrActions(parse("tel:+34123456")).first())
        assertEquals(QrAction.Email, qrActions(parse("mailto:a@b.com")).first())
        assertEquals(QrAction.AddToCalendar, qrActions(parse("BEGIN:VEVENT\nSUMMARY:x\nDTSTART:20261224T200000\nEND:VEVENT")).first())
        assertEquals(QrAction.OpenLocation, qrActions(parse("geo:1.5,2.5")).first())
    }

    @Test
    fun urlWarningsFollowTheParserFlags() {
        assertEquals(emptyList<QrWarning>(), qrWarnings(parse("https://example.com/a")))
        assertEquals(listOf(QrWarning.NotHttps), qrWarnings(parse("http://example.com")))
        assertEquals(listOf(QrWarning.LookalikeHost), qrWarnings(parse("https://xn--pple-43d.com/login")))
        assertEquals(listOf(QrWarning.UserInfo), qrWarnings(parse("https://example.com@evil.test/")))
        assertEquals(
            listOf(QrWarning.NotHttps, QrWarning.LookalikeHost, QrWarning.UserInfo),
            qrWarnings(parse("http://paypal.com@xn--pple-43d.com/")),
        )
    }

    @Test
    fun wifiDetailsNeverIncludeThePassword() {
        val details = qrDetails(parse("WIFI:T:WPA;S:Cafe;P:hunter2;;"))
        assertEquals(listOf(QrDetail(QrDetailLabel.Network, "Cafe")), details)
        assertFalse(details.any { "hunter2" in it.value })
    }

    @Test
    fun contactDetailsListEveryField() {
        val details = qrDetails(parse("BEGIN:VCARD\nVERSION:3.0\nFN:Ana Ruiz\nORG:Acme\nTEL:+34123456\nEMAIL:ana@acme.test\nEND:VCARD"))
        assertEquals(
            listOf(
                QrDetail(QrDetailLabel.Name, "Ana Ruiz"),
                QrDetail(QrDetailLabel.Organization, "Acme"),
                QrDetail(QrDetailLabel.Phone, "+34123456"),
                QrDetail(QrDetailLabel.Email, "ana@acme.test"),
            ),
            details,
        )
    }

    @Test
    fun eventTimesFormatInTheGivenLocaleAndConvertToMillis() {
        val event = parse("BEGIN:VEVENT\nSUMMARY:Party\nDTSTART:20261224T200000Z\nLOCATION:Home\nEND:VEVENT") as QrPayload.CalendarEvent
        val details = qrDetails(event, Locale.US, ZoneId.of("UTC"))
        assertTrue(qrDetails(event, Locale.US, ZoneId.of("Asia/Tokyo"))[1].value.contains("Dec 25, 2026"))
        assertEquals(QrDetail(QrDetailLabel.Event, "Party"), details[0])
        assertEquals(QrDetailLabel.Starts, details[1].label)
        assertTrue(details[1].value.contains("Dec 24, 2026"))
        assertEquals(QrDetail(QrDetailLabel.Place, "Home"), details[2])
        assertEquals(1_798_142_400_000L, event.start!!.epochMillis(ZoneId.of("Asia/Tokyo")))
        val floating = parse("BEGIN:VEVENT\nDTSTART:20261224T200000\nEND:VEVENT") as QrPayload.CalendarEvent
        assertEquals(1_798_110_000_000L, floating.start!!.epochMillis(ZoneId.of("Asia/Tokyo")))
    }

    @Test
    fun aPhotoScannedWithoutCodesIsNotScannedAgain() = runBlocking {
        var scans = 0
        val result = resolveQrCodes(emptyList()) { scans++; listOf(QrViewerCode(parse("hello"), 0f, 0f, 1f, 1f)) }
        assertTrue(result.isEmpty())
        assertEquals(0, scans)
    }

    @Test
    fun anUnscannedPhotoIsScannedOnDemandAndStoredRowsAreUsedAsIs() = runBlocking {
        val code = QrViewerCode(parse("hello"), 0f, 0f, 1f, 1f)
        assertEquals(listOf(code), resolveQrCodes(null) { listOf(code) })
        assertEquals(listOf(code), resolveQrCodes(listOf(code)) { error("must not scan") })
    }

    @Test
    fun aReplacementFrameScansInMemoryEvenWhenTheOriginalHasStoredCodes() = runBlocking {
        val original = QrViewerCode(parse("https://original.example"), 0f, 0f, 1f, 1f)
        val frame = QrViewerCode(parse("https://frame.example"), 0f, 0f, 1f, 1f)
        var scans = 0
        val scan: suspend () -> List<QrViewerCode> = {
            scans++
            listOf(frame)
        }
        assertEquals(listOf(frame), resolveQrCodes(listOf(original), usePersisted = false, scan = scan))
        assertEquals(listOf(frame), resolveQrCodes(emptyList(), usePersisted = false, scan = scan))
        assertEquals(2, scans)
    }
}
