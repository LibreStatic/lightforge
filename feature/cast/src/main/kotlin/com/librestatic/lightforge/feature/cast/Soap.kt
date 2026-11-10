package com.librestatic.lightforge.feature.cast

import java.util.Locale
import org.w3c.dom.Element

/** A ready-to-send SOAP call: POST [body] to the service control URL with a SOAPACTION header. */
data class SoapRequest(val serviceType: String, val action: String, val body: String) {
    val soapActionHeader: String get() = "\"$serviceType#$action\""
}

enum class CastKind { Video, Image, Audio }

/** The DLNA flags shared by the HTTP headers and the DIDL protocolInfo, so renderers see one consistent story. */
object DlnaFeatures {
    // Interactive transfer (bit 23) for stills; streaming transfer (bit 24) for time-based media.
    private const val FLAGS_INTERACTIVE = "00D00000000000000000000000000000"
    private const val FLAGS_STREAMING = "01700000000000000000000000000000"

    fun transferMode(mimeType: String): String = if (mimeType.startsWith("image/")) "Interactive" else "Streaming"

    /** `OP=00` (no range, no time seek) when the length is unknown or for stills; `OP=01` for ranged video/audio. */
    fun contentFeatures(mimeType: String, lengthKnown: Boolean): String {
        val image = mimeType.startsWith("image/")
        val op = if (image || !lengthKnown) "DLNA.ORG_OP=00" else "DLNA.ORG_OP=01"
        return "$op;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=${if (image) FLAGS_INTERACTIVE else FLAGS_STREAMING}"
    }
}

object DidlLite {
    /** Returns the raw (not yet escaped) DIDL-Lite document for a single item. */
    fun build(title: String, uri: String, mimeType: String, kind: CastKind, lengthKnown: Boolean = true): String {
        val upnpClass = when (kind) {
            CastKind.Video -> "object.item.videoItem"
            CastKind.Image -> "object.item.imageItem.photo"
            CastKind.Audio -> "object.item.audioItem.musicTrack"
        }
        val protocolInfo = "http-get:*:$mimeType:${DlnaFeatures.contentFeatures(mimeType, lengthKnown)}"
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
            "<dc:title>${SoapBuilder.escape(title)}</dc:title>" +
            "<upnp:class>$upnpClass</upnp:class>" +
            "<res protocolInfo=\"${SoapBuilder.escape(protocolInfo)}\">${SoapBuilder.escape(uri)}</res>" +
            "</item></DIDL-Lite>"
    }
}

object SoapBuilder {
    const val AV_TRANSPORT_TYPE = "urn:schemas-upnp-org:service:AVTransport:1"
    const val RENDERING_CONTROL_TYPE = "urn:schemas-upnp-org:service:RenderingControl:1"

    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (c in s) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                // Characters that are illegal in XML 1.0 are dropped.
                else -> if (c.code >= 0x20 || c == '\t' || c == '\n' || c == '\r') sb.append(c)
            }
        }
        return sb.toString()
    }

    fun request(serviceType: String, action: String, args: List<Pair<String, String>>): SoapRequest {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        sb.append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
        sb.append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        sb.append("<u:$action xmlns:u=\"$serviceType\">")
        for ((k, v) in args) sb.append("<$k>").append(escape(v)).append("</$k>")
        sb.append("</u:$action></s:Body></s:Envelope>")
        return SoapRequest(serviceType, action, sb.toString())
    }

    private fun av(action: String, vararg args: Pair<String, String>) =
        request(AV_TRANSPORT_TYPE, action, listOf("InstanceID" to "0") + args)

    private fun rc(action: String, vararg args: Pair<String, String>) =
        request(RENDERING_CONTROL_TYPE, action, listOf("InstanceID" to "0") + args)

    /** [metadata] is the raw DIDL-Lite XML; it is XML-escaped here because it travels as element text. */
    fun setAvTransportUri(uri: String, metadata: String) =
        av("SetAVTransportURI", "CurrentURI" to uri, "CurrentURIMetaData" to metadata)

    fun play() = av("Play", "Speed" to "1")
    fun pause() = av("Pause")
    fun stop() = av("Stop")
    fun seek(positionMs: Long) = av("Seek", "Unit" to "REL_TIME", "Target" to DlnaTime.format(positionMs))
    fun getPositionInfo() = av("GetPositionInfo")
    fun getTransportInfo() = av("GetTransportInfo")
    fun setVolume(percent: Int) =
        rc("SetVolume", "Channel" to "Master", "DesiredVolume" to percent.coerceIn(0, 100).toString())

    fun getVolume() = rc("GetVolume", "Channel" to "Master")
}

object DlnaTime {
    /** Formats milliseconds as H:MM:SS (the UPnP REL_TIME form, whole seconds). */
    fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        return String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
    }

    /** Parses H+:MM:SS[.F+] (optionally signed). Returns null for NOT_IMPLEMENTED or garbage. */
    fun parse(text: String?): Long? {
        val m = PATTERN.matchEntire(text?.trim() ?: return null) ?: return null
        val h = m.groupValues[2].toLong()
        val min = m.groupValues[3].toLong()
        val s = m.groupValues[4].toLong()
        if (min > 59 || s > 59) return null
        val frac = m.groupValues[5].ifEmpty { "0" }.padEnd(3, '0').take(3).toLong()
        val ms = ((h * 60 + min) * 60 + s) * 1000 + frac
        return if (m.groupValues[1] == "-") -ms else ms
    }

    private val PATTERN = Regex("([+-]?)(\\d{1,6}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?(?:/\\d+)?")
}

data class PositionInfo(val trackUri: String?, val durationMs: Long?, val positionMs: Long?)

data class TransportInfo(val state: String, val status: String?)

sealed class DlnaException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Fault(val errorCode: Int?, val description: String?, val httpStatus: Int) :
        DlnaException("SOAP fault ${errorCode ?: "?"}: ${description ?: "unknown"}")

    class Network(cause: Throwable) : DlnaException(cause.message ?: "Network error", cause)
    class Protocol(message: String, cause: Throwable? = null) : DlnaException(message, cause)
}

object SoapParser {
    /** Returns the output arguments of a successful action response, or throws [DlnaException.Fault]/[DlnaException.Protocol]. */
    fun parseResponse(httpStatus: Int, body: String, action: String): Map<String, String> {
        val fault = parseFault(body)
        if (fault != null) throw DlnaException.Fault(fault.first, fault.second, httpStatus)
        if (httpStatus !in 200..299) throw DlnaException.Fault(null, "HTTP $httpStatus", httpStatus)
        val doc = try {
            SecureXml.parse(body)
        } catch (e: DeviceDescriptionException) {
            throw DlnaException.Protocol("Malformed SOAP response", e)
        }
        val responses = doc.getElementsByTagNameNS("*", "${action}Response")
        val el = responses.item(0) as? Element ?: throw DlnaException.Protocol("Missing ${action}Response")
        val out = LinkedHashMap<String, String>()
        var n = el.firstChild
        while (n != null) {
            if (n is Element) out[n.localName ?: n.nodeName] = n.textContent.orEmpty().trim()
            n = n.nextSibling
        }
        return out
    }

    /** Extracts (errorCode, errorDescription) from a UPnP SOAP fault, or null when [body] is not a fault. */
    fun parseFault(body: String): Pair<Int?, String?>? {
        if (!body.contains("Fault")) return null
        val doc = runCatching { SecureXml.parse(body) }.getOrNull() ?: return null
        if (doc.getElementsByTagNameNS("*", "Fault").length == 0) return null
        val code = doc.getElementsByTagNameNS("*", "errorCode").item(0)?.textContent?.trim()?.toIntOrNull()
        val desc = doc.getElementsByTagNameNS("*", "errorDescription").item(0)?.textContent?.trim()
            ?: doc.getElementsByTagName("faultstring").item(0)?.textContent?.trim()
        return code to desc
    }

    fun positionInfo(values: Map<String, String>) = PositionInfo(
        trackUri = values["TrackURI"]?.takeIf { it.isNotEmpty() },
        durationMs = DlnaTime.parse(values["TrackDuration"]),
        positionMs = DlnaTime.parse(values["RelTime"]),
    )

    fun transportInfo(values: Map<String, String>) = TransportInfo(
        state = values["CurrentTransportState"].orEmpty().uppercase(Locale.ROOT),
        status = values["CurrentTransportStatus"],
    )
}
