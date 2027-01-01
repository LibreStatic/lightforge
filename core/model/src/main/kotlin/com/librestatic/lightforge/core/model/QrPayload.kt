package com.librestatic.lightforge.core.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Calendar time from a VEVENT; [utc] is true for a trailing `Z` or for a recognized `TZID` converted to
 * UTC, and [allDay] for a date-only value.
 */
data class QrCalendarTime(val local: LocalDateTime, val utc: Boolean, val allDay: Boolean)

enum class QrWifiSecurity { Open, Wep, Wpa, Wpa3 }

/**
 * What a scanned QR/barcode says, interpreted but never acted on. [type] is the stable key persisted in
 * the index and used by search; [raw] is the trimmed payload exactly as decoded.
 */
sealed interface QrPayload {
    val type: String
    val raw: String

    /**
     * A web-style link. [displayText] is the domain plus path without scheme, userinfo, query or
     * fragment, e.g. `example.com/menu`. The flags mark the usual spoofing tricks so the UI can warn.
     */
    data class Url(
        override val raw: String,
        val url: String,
        val scheme: String,
        val host: String,
        val displayText: String,
        val nonHttps: Boolean,
        val internationalizedHost: Boolean,
        val hasUserInfo: Boolean,
    ) : QrPayload {
        override val type get() = TypeUrl
    }

    data class Wifi(
        override val raw: String,
        val ssid: String,
        val password: String?,
        val security: QrWifiSecurity,
        val hidden: Boolean,
    ) : QrPayload {
        override val type get() = TypeWifi
    }

    data class Contact(
        override val raw: String,
        val name: String?,
        val organization: String?,
        val title: String?,
        val phones: List<String>,
        val emails: List<String>,
        val urls: List<String>,
        val address: String?,
    ) : QrPayload {
        override val type get() = TypeContact
    }

    data class Phone(override val raw: String, val number: String) : QrPayload {
        override val type get() = TypePhone
    }

    data class Email(
        override val raw: String,
        val address: String,
        val subject: String?,
        val body: String?,
    ) : QrPayload {
        override val type get() = TypeEmail
    }

    data class CalendarEvent(
        override val raw: String,
        val summary: String?,
        val start: QrCalendarTime?,
        val end: QrCalendarTime?,
        val location: String?,
        val description: String?,
    ) : QrPayload {
        override val type get() = TypeCalendar
    }

    data class Geo(
        override val raw: String,
        val latitude: Double,
        val longitude: Double,
        val query: String?,
    ) : QrPayload {
        override val type get() = TypeGeo
    }

    /**
     * Anything else. [unsafeScheme] is set for active-content schemes such as `javascript:`: such text is
     * shown with a warning and must never be offered as something to open.
     */
    data class Text(override val raw: String, val unsafeScheme: String? = null) : QrPayload {
        override val type get() = TypeText
    }

    companion object {
        const val TypeUrl = "url"
        const val TypeWifi = "wifi"
        const val TypeContact = "contact"
        const val TypePhone = "phone"
        const val TypeEmail = "email"
        const val TypeCalendar = "calendar"
        const val TypeGeo = "geo"
        const val TypeText = "text"
    }
}

object QrPayloadParser {
    private val UnsafeSchemes = setOf("javascript", "data", "vbscript", "file", "blob", "intent", "content")
    private val SchemePrefix = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
    private val Authority = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://([^/?#]*)([^?#]*)([?#].*)?$")
    private val BareEmail = Regex("^[^\\s@:/]+@[^\\s@:/]+\\.[^\\s@:/]{2,}$")
    private val PhoneNumber = Regex("^[+]?[0-9 ()./#*-]{2,}$")

    /**
     * [format] is the barcode symbology name when known. It does not change the result today: the payload
     * grammar alone decides, so a product code with digits only comes out as [QrPayload.Text].
     */
    @Suppress("UNUSED_PARAMETER")
    fun parse(raw: String, format: String? = null): QrPayload {
        val text = raw.trim()
        val scheme = SchemePrefix.find(text)?.groupValues?.get(1)?.lowercase()
        val parsed = when {
            text.isEmpty() -> null
            text.startsWith("WIFI:", ignoreCase = true) -> parseWifi(text)
            text.startsWith("BEGIN:VCARD", ignoreCase = true) -> parseVCard(text)
            text.startsWith("MECARD:", ignoreCase = true) -> parseMeCard(text)
            text.startsWith("BEGIN:VEVENT", ignoreCase = true) ||
                text.startsWith("BEGIN:VCALENDAR", ignoreCase = true) -> parseCalendar(text)
            text.startsWith("MATMSG:", ignoreCase = true) -> parseMatMsg(text)
            scheme == "tel" -> parseTel(text)
            scheme == "mailto" -> parseMailto(text)
            scheme == "geo" -> parseGeo(text)
            scheme != null -> parseUrl(text)
            text.startsWith("www.", ignoreCase = true) -> parseUrl("https://$text", raw = text)
            BareEmail.matches(text) -> QrPayload.Email(text, text, null, null)
            else -> null
        }
        return parsed ?: QrPayload.Text(text, unsafeScheme = scheme?.takeIf { it in UnsafeSchemes })
    }

    private fun parseUrl(text: String, raw: String = text): QrPayload.Url? {
        val match = Authority.matchEntire(text) ?: return null
        val scheme = match.groupValues[1].lowercase()
        if (scheme in UnsafeSchemes) return null
        val authority = match.groupValues[2]
        val path = match.groupValues[3]
        val hasUserInfo = authority.contains('@')
        var host = authority.substringAfterLast('@')
        host = if (host.startsWith("[")) host.substringBefore(']') + "]" else host.substringBefore(':')
        host = host.lowercase()
        if (host.isEmpty() || host.any { it.isWhitespace() }) return null
        val internationalized = host.any { it.code > 127 } || host.split('.').any { it.startsWith("xn--") }
        val shownPath = if (path == "/") "" else path
        return QrPayload.Url(
            raw = raw,
            url = text,
            scheme = scheme,
            host = host,
            displayText = host + shownPath,
            nonHttps = scheme != "https",
            internationalizedHost = internationalized,
            hasUserInfo = hasUserInfo,
        )
    }

    /** Splits `A:1;B:2;;` style bodies where `\` escapes the next character, keeping fields in order. */
    private fun fields(body: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val key = StringBuilder()
        val value = StringBuilder()
        var inValue = false
        var escaped = false
        fun flush() {
            if (key.isNotEmpty() || value.isNotEmpty()) out += key.toString().uppercase() to value.toString()
            key.clear(); value.clear(); inValue = false
        }
        for (c in body) {
            when {
                escaped -> { (if (inValue) value else key).append(c); escaped = false }
                c == '\\' -> escaped = true
                c == ';' -> flush()
                c == ':' && !inValue -> inValue = true
                else -> (if (inValue) value else key).append(c)
            }
        }
        flush()
        return out
    }

    private fun parseWifi(text: String): QrPayload.Wifi? {
        val map = fields(text.substring("WIFI:".length)).toMap()
        val ssid = map["S"]?.takeIf { it.isNotEmpty() } ?: return null
        val security = when (map["T"]?.uppercase()) {
            "WEP" -> QrWifiSecurity.Wep
            "SAE" -> QrWifiSecurity.Wpa3
            null, "", "NOPASS" -> QrWifiSecurity.Open
            else -> QrWifiSecurity.Wpa
        }
        return QrPayload.Wifi(
            raw = text,
            ssid = ssid,
            password = map["P"]?.takeIf { it.isNotEmpty() && security != QrWifiSecurity.Open },
            security = security,
            hidden = map["H"].equals("true", ignoreCase = true),
        )
    }

    private fun parseMeCard(text: String): QrPayload.Contact? {
        val fields = fields(text.substring("MECARD:".length))
        fun all(key: String) = fields.filter { it.first == key }.map { it.second }.filter { it.isNotBlank() }
        // MECARD names are "Last,First".
        val name = all("N").firstOrNull()?.split(',')?.map(String::trim)?.reversed()?.filter { it.isNotEmpty() }
            ?.joinToString(" ")?.takeIf { it.isNotEmpty() }
        val contact = QrPayload.Contact(
            raw = text,
            name = name,
            organization = all("ORG").firstOrNull(),
            title = null,
            phones = all("TEL"),
            emails = all("EMAIL"),
            urls = all("URL"),
            address = all("ADR").firstOrNull()?.split(',')?.map(String::trim)?.filter { it.isNotEmpty() }
                ?.joinToString(", ")?.takeIf { it.isNotEmpty() },
        )
        return contact.takeIf { it.hasContent() }
    }

    private fun QrPayload.Contact.hasContent() =
        name != null || organization != null || phones.isNotEmpty() || emails.isNotEmpty() || urls.isNotEmpty()

    /** A content line of a vCard/iCalendar body: upper-case name, parameters in upper-case, raw value. */
    private data class Line(val name: String, val params: Map<String, String>, val value: String)

    private fun findUnquoted(text: String, delimiter: Char): Int {
        var quoted = false
        for ((index, ch) in text.withIndex()) {
            if (ch == '"') {
                quoted = !quoted
            } else if (ch == delimiter && !quoted) {
                return index
            }
        }
        return -1
    }

    private fun splitUnquoted(text: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        var quoted = false
        var start = 0
        for ((index, ch) in text.withIndex()) {
            if (ch == '"') {
                quoted = !quoted
            } else if (ch == delimiter && !quoted) {
                out += text.substring(start, index)
                start = index + 1
            }
        }
        out += text.substring(start)
        return out
    }

    private fun contentLines(text: String): List<Line> {
        // Folded lines continue with a leading space or tab.
        val unfolded = mutableListOf<String>()
        for (line in text.lines()) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && unfolded.isNotEmpty()) {
                unfolded[unfolded.lastIndex] = unfolded.last() + line.substring(1)
            } else {
                unfolded += line.trimEnd('\r')
            }
        }
        return unfolded.mapNotNull { line ->
            val colon = findUnquoted(line, ':')
            if (colon <= 0) return@mapNotNull null
            val parts = splitUnquoted(line.substring(0, colon), ';')
            val name = parts.firstOrNull().orEmpty().substringAfterLast('.').uppercase()
            if (name.isEmpty()) return@mapNotNull null
            val params = buildMap {
                for (part in parts.drop(1)) {
                    val eq = part.indexOf('=')
                    if (eq <= 0) continue
                    val key = part.substring(0, eq).trim().uppercase()
                    val value = part.substring(eq + 1).trim().removeSurrounding("\"")
                    put(key, value)
                }
            }
            Line(name, params, line.substring(colon + 1))
        }
    }

    private fun unescapeText(value: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                val next = value[i + 1]
                out.append(if (next == 'n' || next == 'N') '\n' else next)
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun String.components(): List<String> = buildList {
        var start = 0
        var escaped = false
        for ((index, ch) in this@components.withIndex()) {
            if (ch == ';' && !escaped) {
                add(unescapeText(substring(start, index)).trim())
                start = index + 1
            }
            escaped = !escaped && ch == '\\'
        }
        add(unescapeText(substring(start)).trim())
    }

    private fun parseVCard(text: String): QrPayload.Contact? {
        val lines = contentLines(text)
        fun all(name: String) = lines.filter { it.name == name }.map { unescapeText(it.value).trim() }.filter { it.isNotEmpty() }
        val structured = lines.firstOrNull { it.name == "N" }?.value
            ?.components()
            ?.let { parts -> listOf(parts.getOrNull(3), parts.getOrNull(1), parts.getOrNull(2), parts.getOrNull(0)) }
            ?.filter { !it.isNullOrBlank() }?.joinToString(" ")?.takeIf { it.isNotBlank() }
        val address = lines.firstOrNull { it.name == "ADR" }?.value
            ?.components()?.filter { it.isNotEmpty() }
            ?.joinToString(", ")?.takeIf { it.isNotEmpty() }
        val contact = QrPayload.Contact(
            raw = text,
            name = all("FN").firstOrNull() ?: structured,
            organization = lines.firstOrNull { it.name == "ORG" }?.value?.components()
                ?.filter(String::isNotBlank)?.joinToString(", ")?.takeIf { it.isNotEmpty() },
            title = all("TITLE").firstOrNull(),
            phones = all("TEL"),
            emails = all("EMAIL"),
            urls = all("URL"),
            address = address,
        )
        return contact.takeIf { it.hasContent() }
    }

    private fun parseCalendar(text: String): QrPayload.CalendarEvent? {
        val lines = contentLines(text)
        val eventLines = firstEventLines(lines) ?: return null
        fun first(name: String) = eventLines.firstOrNull { it.name == name }
        fun textOf(name: String) = first(name)?.value?.let(::unescapeText)?.trim()?.takeIf { it.isNotEmpty() }
        val start = first("DTSTART")?.let(::parseCalendarTime) ?: CalendarTimeResult(null)
        val end = first("DTEND")?.let(::parseCalendarTime) ?: CalendarTimeResult(null)
        if (start.unsupportedZone || end.unsupportedZone) return null
        val event = QrPayload.CalendarEvent(
            raw = text,
            summary = textOf("SUMMARY"),
            start = start.time,
            end = end.time,
            location = textOf("LOCATION"),
            description = textOf("DESCRIPTION"),
        )
        return event.takeIf { it.summary != null || it.start != null }
    }

    /** Direct properties of the first VEVENT, skipping time zones and nested components such as VALARM. */
    private fun firstEventLines(lines: List<Line>): List<Line>? {
        val start = lines.indexOfFirst {
            it.name == "BEGIN" && it.value.trim().equals("VEVENT", ignoreCase = true)
        }
        if (start < 0) return null
        val properties = mutableListOf<Line>()
        var nested = 0
        for (index in start + 1 until lines.size) {
            val line = lines[index]
            when {
                line.name == "BEGIN" -> nested++
                line.name == "END" -> {
                    if (nested == 0) break
                    nested--
                }
                nested == 0 -> properties += line
            }
        }
        return properties
    }

    private data class CalendarTimeResult(val time: QrCalendarTime?, val unsupportedZone: Boolean = false)

    private fun zoneIdOrNull(tzid: String): ZoneId? {
        val id = tzid.trim().trim('"')
        if (id.isEmpty()) return null
        return runCatching { ZoneId.of(id) }.getOrNull()
            ?: id.takeIf { it.startsWith("/") }?.let { runCatching { ZoneId.of(it.substring(1)) }.getOrNull() }
    }

    private fun parseCalendarTime(line: Line): CalendarTimeResult {
        val tzid = line.params["TZID"]
        val zone = tzid?.let(::zoneIdOrNull)
        if (tzid != null && zone == null) return CalendarTimeResult(time = null, unsupportedZone = true)
        val time = runCatching { parseCalendarTimeValue(line.value, zone) }.getOrNull()
        return CalendarTimeResult(time)
    }

    private fun parseCalendarTimeValue(value: String, zone: ZoneId?): QrCalendarTime? {
        val v = value.trim()
        val utc = v.endsWith("Z", ignoreCase = true)
        val digits = v.removeSuffix("Z").removeSuffix("z")
        fun int(from: Int, to: Int) = digits.substring(from, to).toInt()
        return when (digits.length) {
            8 -> QrCalendarTime(LocalDate.of(int(0, 4), int(4, 6), int(6, 8)).atStartOfDay(), utc = false, allDay = true)
            15 -> {
                require(digits[8] == 'T' || digits[8] == 't')
                val time = LocalTime.of(int(9, 11), int(11, 13), int(13, 15))
                val local = LocalDate.of(int(0, 4), int(4, 6), int(6, 8)).atTime(time)
                val converted = if (!utc && zone != null) {
                    local.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()
                } else {
                    local
                }
                QrCalendarTime(converted, utc = utc || zone != null, allDay = false)
            }
            else -> null
        }
    }

    private fun parseTel(text: String): QrPayload.Phone? {
        val parts = text.substring("tel:".length).split(';')
        val number = parts.first().trim()
        if (!PhoneNumber.matches(number)) return null
        if (parts.size == 1) return QrPayload.Phone(text, number)
        // Preserve unsupported parameters as text rather than dialing an incomplete number.
        if (parts.size != 2 || !parts[1].matches(Regex("ext=[0-9]+", RegexOption.IGNORE_CASE))) return null
        return QrPayload.Phone(text, number + ";" + parts[1].substringAfter('='))
    }

    private fun parseMailto(text: String): QrPayload.Email? {
        val rest = text.substring("mailto:".length)
        val address = percentDecode(rest.substringBefore('?')).trim()
        if (address.isEmpty() || address.any { it.isWhitespace() } || '@' !in address) return null
        val query = rest.substringAfter('?', "")
            .split('&').filter { it.contains('=') }
            .associate { it.substringBefore('=').lowercase() to percentDecode(it.substringAfter('=')) }
        return QrPayload.Email(text, address, query["subject"]?.takeIf { it.isNotEmpty() }, query["body"]?.takeIf { it.isNotEmpty() })
    }

    private fun parseMatMsg(text: String): QrPayload.Email? {
        val map = fields(text.substring("MATMSG:".length)).toMap()
        val address = map["TO"]?.trim()?.takeIf { it.isNotEmpty() && '@' in it } ?: return null
        return QrPayload.Email(text, address, map["SUB"]?.takeIf { it.isNotEmpty() }, map["BODY"]?.takeIf { it.isNotEmpty() })
    }

    private fun parseGeo(text: String): QrPayload.Geo? {
        val rest = text.substring("geo:".length)
        val coordinates = rest.substringBefore('?').substringBefore(';').split(',')
        if (coordinates.size < 2) return null
        val latitude = coordinates[0].trim().toDoubleOrNull() ?: return null
        val longitude = coordinates[1].trim().toDoubleOrNull() ?: return null
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        val query = rest.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("q=") }?.substringAfter('=')?.let(::percentDecode)?.takeIf { it.isNotBlank() }
        return QrPayload.Geo(text, latitude, longitude, query)
    }

    private fun percentDecode(value: String): String = runCatching {
        java.net.URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(value)
}
