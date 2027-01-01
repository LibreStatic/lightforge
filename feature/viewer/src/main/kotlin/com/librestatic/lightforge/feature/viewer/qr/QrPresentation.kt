package com.librestatic.lightforge.feature.viewer.qr

import android.graphics.Bitmap
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.QrCalendarTime
import com.librestatic.lightforge.core.model.QrPayload
import com.librestatic.lightforge.core.model.QrWifiSecurity
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** A code found in the photo; the bounds are fractions (0..1) of the image, like text selection's. */
data class QrViewerCode(
    val payload: QrPayload,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** Where the viewer gets the codes of the photo it shows, provided by the app. */
interface ViewerQrSource {
    /**
     * Codes the background index holds for [key]: a list (possibly empty) once the photo was scanned in
     * its current version, null while it has not been, so the viewer scans it on demand.
     */
    fun persisted(key: MediaKey): Flow<List<QrViewerCode>?>

    /** Scans a screen-resolution bitmap on demand. In memory only: the result is never persisted. */
    suspend fun scan(bitmap: Bitmap): List<QrViewerCode>
}

/**
 * Stored rows win once the index scanned the photo, even with no codes; only an unscanned photo is
 * scanned here. Replacement images (for example a chosen motion-photo frame) pass [usePersisted] as
 * false so the original's stored rows, including an empty list, never describe the displayed frame.
 */
internal suspend fun resolveQrCodes(
    stored: List<QrViewerCode>?,
    usePersisted: Boolean = true,
    scan: suspend () -> List<QrViewerCode>,
): List<QrViewerCode> = if (usePersisted) stored ?: scan() else scan()

internal enum class QrKind { Link, Wifi, Contact, Phone, Email, Event, Place, Text }

internal fun QrPayload.kind(): QrKind = when (this) {
    is QrPayload.Url -> QrKind.Link
    is QrPayload.Wifi -> QrKind.Wifi
    is QrPayload.Contact -> QrKind.Contact
    is QrPayload.Phone -> QrKind.Phone
    is QrPayload.Email -> QrKind.Email
    is QrPayload.CalendarEvent -> QrKind.Event
    is QrPayload.Geo -> QrKind.Place
    is QrPayload.Text -> QrKind.Text
}

/** What a chip says; the localized wording is resolved by the UI. */
internal sealed interface QrChipText {
    data class Verbatim(val text: String) : QrChipText
    data class ConnectWifi(val ssid: String) : QrChipText
    data object AddContact : QrChipText
    data object AddEvent : QrChipText
}

internal const val QrChipMaxChars = 32

internal fun qrChipText(payload: QrPayload): QrChipText = when (payload) {
    is QrPayload.Url -> QrChipText.Verbatim(ellipsize(payload.displayText, QrChipMaxChars))
    is QrPayload.Wifi -> QrChipText.ConnectWifi(ellipsize(payload.ssid, QrChipMaxChars))
    is QrPayload.Contact -> QrChipText.AddContact
    is QrPayload.Phone -> QrChipText.Verbatim(ellipsize(payload.number, QrChipMaxChars))
    is QrPayload.Email -> QrChipText.Verbatim(ellipsize(payload.address, QrChipMaxChars))
    is QrPayload.CalendarEvent -> QrChipText.AddEvent
    is QrPayload.Geo -> QrChipText.Verbatim(coordinates(payload))
    is QrPayload.Text -> QrChipText.Verbatim(ellipsize(payload.raw, QrChipMaxChars))
}

/** One line of at most [max] characters: whitespace runs collapse and a cut ends in an ellipsis. */
internal fun ellipsize(text: String, max: Int): String {
    val flat = text.trim().replace(Regex("\\s+"), " ")
    if (max <= 1) return if (max == 1 && flat.isNotEmpty()) "…" else ""
    if (flat.length <= max) return flat
    val end = if (flat[max - 2].isHighSurrogate()) max - 2 else max - 1
    return flat.take(end).trimEnd() + "…"
}

internal fun coordinates(geo: QrPayload.Geo): String =
    String.format(Locale.ROOT, "%.5f, %.5f", geo.latitude, geo.longitude)

enum class QrAction {
    Open, Copy, Share, ConnectWifi, CopyPassword, AddContact, Call, Email, AddToCalendar, OpenLocation,
}

/** The actions the sheet offers, the main one first. Active-content text only ever gets [QrAction.Copy]. */
internal fun qrActions(payload: QrPayload): List<QrAction> = when (payload) {
    is QrPayload.Url -> listOf(QrAction.Open, QrAction.Copy, QrAction.Share)
    is QrPayload.Wifi -> buildList {
        // WifiNetworkSuggestion cannot describe WEP, so such a network can only be typed in by hand.
        if (payload.security != QrWifiSecurity.Wep) add(QrAction.ConnectWifi)
        if (!payload.password.isNullOrEmpty()) add(QrAction.CopyPassword)
        if (isEmpty()) add(QrAction.Copy)
    }
    is QrPayload.Contact -> listOf(QrAction.AddContact, QrAction.Copy, QrAction.Share)
    is QrPayload.Phone -> listOf(QrAction.Call, QrAction.Copy)
    is QrPayload.Email -> listOf(QrAction.Email, QrAction.Copy)
    is QrPayload.CalendarEvent -> listOf(QrAction.AddToCalendar, QrAction.Copy)
    is QrPayload.Geo -> listOf(QrAction.OpenLocation, QrAction.Copy)
    is QrPayload.Text ->
        if (payload.unsafeScheme != null) listOf(QrAction.Copy) else listOf(QrAction.Copy, QrAction.Share)
}

internal enum class QrWarning { NotHttps, LookalikeHost, UserInfo, UnsafeScheme }

internal fun qrWarnings(payload: QrPayload): List<QrWarning> = when (payload) {
    is QrPayload.Url -> buildList {
        if (payload.nonHttps) add(QrWarning.NotHttps)
        if (payload.internationalizedHost) add(QrWarning.LookalikeHost)
        if (payload.hasUserInfo) add(QrWarning.UserInfo)
    }
    is QrPayload.Text -> if (payload.unsafeScheme != null) listOf(QrWarning.UnsafeScheme) else emptyList()
    else -> emptyList()
}

internal enum class QrDetailLabel {
    Network, Name, Organization, JobTitle, Phone, Email, Website, Address, Subject, Message,
    Event, Starts, Ends, Place, Description, Coordinates, Query,
}

internal data class QrDetail(val label: QrDetailLabel, val value: String)

/**
 * The labelled fields the sheet lists under the main text. A password is never one of them: it can
 * only be copied. A URL, phone number, address or plain text has no extra fields, the sheet shows
 * its full text instead.
 */
internal fun qrDetails(payload: QrPayload, locale: Locale = Locale.getDefault(), zone: ZoneId = ZoneId.systemDefault()): List<QrDetail> {
    fun field(label: QrDetailLabel, value: String?) = value?.takeIf { it.isNotBlank() }?.let { QrDetail(label, it) }
    return when (payload) {
        is QrPayload.Wifi -> listOfNotNull(field(QrDetailLabel.Network, payload.ssid))
        is QrPayload.Contact -> listOfNotNull(
            field(QrDetailLabel.Name, payload.name),
            field(QrDetailLabel.Organization, payload.organization),
            field(QrDetailLabel.JobTitle, payload.title),
        ) + payload.phones.mapNotNull { field(QrDetailLabel.Phone, it) } +
            payload.emails.mapNotNull { field(QrDetailLabel.Email, it) } +
            payload.urls.mapNotNull { field(QrDetailLabel.Website, it) } +
            listOfNotNull(field(QrDetailLabel.Address, payload.address))
        is QrPayload.Email -> listOfNotNull(
            field(QrDetailLabel.Email, payload.address),
            field(QrDetailLabel.Subject, payload.subject),
            field(QrDetailLabel.Message, payload.body),
        )
        is QrPayload.CalendarEvent -> listOfNotNull(
            field(QrDetailLabel.Event, payload.summary),
            field(QrDetailLabel.Starts, payload.start?.let { formatTime(it, locale, zone) }),
            field(QrDetailLabel.Ends, payload.end?.let { formatTime(it, locale, zone) }),
            field(QrDetailLabel.Place, payload.location),
            field(QrDetailLabel.Description, payload.description),
        )
        is QrPayload.Geo -> listOfNotNull(
            field(QrDetailLabel.Coordinates, coordinates(payload)),
            field(QrDetailLabel.Query, payload.query),
        )
        is QrPayload.Url, is QrPayload.Phone, is QrPayload.Text -> emptyList()
    }
}

private fun formatTime(time: QrCalendarTime, locale: Locale, zone: ZoneId): String {
    val style = if (time.allDay) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    } else {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    }
    val local = if (time.utc && !time.allDay) {
        time.local.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime()
    } else time.local
    return style.withLocale(locale).format(local)
}

/** Epoch millis of a VEVENT time: `Z` times are UTC, floating ones are read in [zone]. */
internal fun QrCalendarTime.epochMillis(zone: ZoneId = ZoneId.systemDefault()): Long =
    local.atZone(if (utc) ZoneOffset.UTC else zone).toInstant().toEpochMilli()
