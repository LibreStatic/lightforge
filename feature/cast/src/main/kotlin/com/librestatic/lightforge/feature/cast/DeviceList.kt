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
        val previous = byUdn.put(key, device)
        return previous != device
    }

    /** Removes the device a `ssdp:byebye` USN names ("uuid:x::urn:..."); returns true when one was removed. */
    fun remove(usn: String): Boolean = byUdn.remove(udnOf(usn)) != null

    fun clear() = byUdn.clear()

    companion object {
        fun udnOf(usn: String): String = usn.substringBefore("::").lowercase()

        /**
         * A device description is only fetched from a plain-http address on the local network, so a
         * crafted announcement cannot make the phone request arbitrary or internet URLs.
         */
        fun isLanLocation(location: String): Boolean {
            val uri = runCatching { URI(location) }.getOrNull() ?: return false
            if (uri.scheme?.lowercase() != "http") return false
            val host = uri.host ?: return false
            if (!host.all { it.isDigit() || it == '.' }) return false
            val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            return address.isSiteLocalAddress || address.isLinkLocalAddress
        }
    }
}
