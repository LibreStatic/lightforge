package com.librestatic.lightforge.feature.cast

import java.util.Locale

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
            "<dc:title>${escapeXml(title)}</dc:title>" +
            "<upnp:class>$upnpClass</upnp:class>" +
            "<res protocolInfo=\"${escapeXml(protocolInfo)}\">${escapeXml(uri)}</res>" +
            "</item></DIDL-Lite>"
    }
}

private fun escapeXml(s: String): String {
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

/** What a cast session needs from a renderer; [JupnpRendererControl] is the UPnP implementation. */
interface RendererControl {
    suspend fun setAvTransportUri(uri: String, metadata: String)
    suspend fun play()
    suspend fun pause()
    suspend fun stop()
    suspend fun seek(positionMs: Long)
    suspend fun getPositionInfo(): PositionInfo
    suspend fun getTransportInfo(): TransportInfo
    suspend fun setVolume(percent: Int)
    suspend fun getVolume(): Int
}

data class PositionInfo(val trackUri: String?, val durationMs: Long?, val positionMs: Long?)

data class TransportInfo(val state: String, val status: String?)

sealed class DlnaException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Fault(val errorCode: Int?, val description: String?, val httpStatus: Int) :
        DlnaException("SOAP fault ${errorCode ?: "?"}: ${description ?: "unknown"}")

    class Network(cause: Throwable) : DlnaException(cause.message ?: "Network error", cause)
    class Protocol(message: String, cause: Throwable? = null) : DlnaException(message, cause)
}
