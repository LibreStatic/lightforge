package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.net.InetAddress
import java.net.NetworkInterface
import org.jupnp.transport.impl.NetworkAddressFactoryImpl

/** Which interface and address UPnP may use: the Wi-Fi link only, never cellular, a VPN or loopback. */
internal class WifiInterfaceFilter(private val interfaceName: String?, private val address: InetAddress) {
    constructor(wifi: WifiState.Connected) : this(wifi.interfaceName, wifi.address)

    fun isUsableInterface(name: String, up: Boolean, loopback: Boolean): Boolean =
        up && !loopback && (interfaceName == null || name == interfaceName)

    fun isUsableAddress(name: String, candidate: InetAddress): Boolean =
        candidate == address && (interfaceName == null || name == interfaceName)
}

/**
 * jUPnP's address factory restricted to the Wi-Fi interface and its IPv4 address. The superclass discovers
 * interfaces from its constructor, before any subclass field exists, so the filter travels in a thread-local.
 */
internal class WifiNetworkAddressFactory private constructor() : NetworkAddressFactoryImpl(0, 0) {
    override fun isUsableNetworkInterface(iface: NetworkInterface): Boolean {
        val f = FILTER.get() ?: return false
        return f.isUsableInterface(iface.name, iface.isUp, iface.isLoopback)
    }

    override fun isUsableAddress(networkInterface: NetworkInterface, address: InetAddress): Boolean {
        val f = FILTER.get() ?: return false
        return f.isUsableAddress(networkInterface.name, address)
    }

    companion object {
        private val FILTER = ThreadLocal<WifiInterfaceFilter?>()

        fun create(wifi: WifiState.Connected): WifiNetworkAddressFactory = create(WifiInterfaceFilter(wifi))

        internal fun create(filter: WifiInterfaceFilter): WifiNetworkAddressFactory {
            FILTER.set(filter)
            try {
                return WifiNetworkAddressFactory()
            } finally {
                FILTER.remove()
            }
        }
    }
}
