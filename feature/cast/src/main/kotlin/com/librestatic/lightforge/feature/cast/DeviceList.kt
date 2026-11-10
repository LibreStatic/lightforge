package com.librestatic.lightforge.feature.cast

import java.net.InetAddress
import java.net.URI

/** Renderers found so far, one per UDN. */
class DeviceList {
    private val byUdn = LinkedHashMap<String, RendererDevice>()

    val devices: List<RendererDevice> get() = byUdn.values.toList()

    /** Adds or refreshes [device]; returns true when the list changed. */
    fun add(device: RendererDevice): Boolean {
        val key = device.udn.lowercase()
        if (key !in byUdn && byUdn.size >= MAX_DEVICES) return false
        val previous = byUdn.put(key, device)
        return previous != device
    }

    /** Removes the device a `ssdp:byebye` USN names ("uuid:x::urn:..."); returns true when one was removed. */
    fun remove(usn: String): Boolean = byUdn.remove(udnOf(usn)) != null

    fun clear() = byUdn.clear()

    companion object {
        const val MAX_DEVICES = 64

        fun udnOf(usn: String): String = usn.substringBefore("::").lowercase()

        /**
         * A device description is only fetched from a plain-http address on the local network, so a
         * crafted announcement cannot make the phone request arbitrary or internet URLs.
         */
        fun isLanLocation(location: String): Boolean {
            val uri = runCatching { URI(location) }.getOrNull() ?: return false
            if (uri.scheme?.lowercase() != "http") return false
            val host = uri.host ?: return false
            val address = Ipv4.parse(host) ?: return false
            return address.isSiteLocalAddress || address.isLinkLocalAddress
        }
    }
}

/** Checks that an announced LOCATION really belongs to the datagram's sender and to the Wi-Fi subnet. */
object LocationPolicy {
    fun isAcceptable(location: String, source: InetAddress?, local: InetAddress, prefixLength: Int): Boolean {
        if (source == null || !DeviceList.isLanLocation(location)) return false
        val host = runCatching { URI(location).host }.getOrNull() ?: return false
        val address = Ipv4.parse(host) ?: return false
        return address == source && sameSubnet(address, local, prefixLength)
    }

    fun sameSubnet(a: InetAddress, b: InetAddress, prefixLength: Int): Boolean {
        val x = a.address
        val y = b.address
        if (x.size != y.size || prefixLength !in 0..(x.size * 8)) return false
        var bits = prefixLength
        for (i in x.indices) {
            if (bits <= 0) break
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((x[i].toInt() and mask) != (y[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }
}

/** The one place a host string becomes an address without name resolution: strict dotted-quad IPv4 only. */
object Ipv4 {
    /** Four decimal octets 0-255 without leading zeros or any other characters, else null. Never resolves a name. */
    fun parse(host: String?): InetAddress? {
        if (host == null) return null
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for ((i, part) in parts.withIndex()) {
            if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val value = part.toInt()
            if (value > 255) return null
            bytes[i] = value.toByte()
        }
        return InetAddress.getByAddress(bytes)
    }
}
