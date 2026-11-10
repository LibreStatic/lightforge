package com.librestatic.lightforge.feature.cast

import java.util.Locale

/** One SSDP announcement: an M-SEARCH response or a NOTIFY (alive/byebye). */
data class SsdpAnnouncement(
    val usn: String,
    /** The ST (response) or NT (notify) header. */
    val target: String,
    /** Null only for byebye notifications, which may omit LOCATION. */
    val location: String?,
    val maxAgeSeconds: Int?,
    val alive: Boolean,
    /** Where the datagram came from; set by the socket, not by the sender's headers. */
    val source: java.net.InetAddress? = null,
) {
    val isMediaRenderer: Boolean get() = target.contains(":device:MediaRenderer:", ignoreCase = true)

    /** The UDN part of the USN (`uuid:...::urn:...` becomes `uuid:...`). */
    val udn: String get() = usn.substringBefore("::")
}

object SsdpParser {
    const val MULTICAST_HOST = "239.255.255.250"
    const val MULTICAST_PORT = 1900
    const val MEDIA_RENDERER_ST = "urn:schemas-upnp-org:device:MediaRenderer:1"

    fun buildMSearch(searchTarget: String = MEDIA_RENDERER_ST, maxWaitSeconds: Int = 2): ByteArray =
        (
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: $MULTICAST_HOST:$MULTICAST_PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: $maxWaitSeconds\r\n" +
                "ST: $searchTarget\r\n" +
                "USER-AGENT: Lightforge/1.0 UPnP/1.1\r\n\r\n"
            ).toByteArray(Charsets.US_ASCII)

    fun parse(bytes: ByteArray, length: Int = bytes.size): SsdpAnnouncement? =
        runCatching { parse(String(bytes, 0, length.coerceIn(0, bytes.size), Charsets.UTF_8)) }.getOrNull()

    fun parse(text: String): SsdpAnnouncement? {
        val lines = text.split("\r\n", "\n")
        val start = lines.firstOrNull()?.trim()?.uppercase(Locale.ROOT) ?: return null
        val isResponse = start.startsWith("HTTP/1.") && start.split(" ").getOrNull(1) == "200"
        val isNotify = start.startsWith("NOTIFY ")
        if (!isResponse && !isNotify) return null
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers.putIfAbsent(line.substring(0, idx).trim().lowercase(Locale.ROOT), line.substring(idx + 1).trim())
        }
        val usn = headers["usn"]?.takeIf { it.isNotBlank() } ?: return null
        val target = (if (isResponse) headers["st"] else headers["nt"])?.takeIf { it.isNotBlank() } ?: return null
        val alive = if (isNotify) {
            val nts = headers["nts"]?.lowercase(Locale.ROOT) ?: return null
            when {
                nts.contains("byebye") -> false
                nts.contains("alive") || nts.contains("update") -> true
                else -> return null
            }
        } else {
            true
        }
        val location = headers["location"]?.takeIf { it.isNotBlank() }
        if (alive && location == null) return null
        val maxAge = headers["cache-control"]?.let { MAX_AGE.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        return SsdpAnnouncement(usn, target, location, maxAge, alive)
    }

    private val MAX_AGE = Regex("max-age\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE)
}
