package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.LinkProperties
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** The Wi-Fi network cast traffic is allowed to use. Mobile data and VPNs are never considered. */
sealed interface WifiState {
    /** The system has not said yet whether there is Wi-Fi; shown as searching so the sheet never flashes "no Wi-Fi". */
    data object Checking : WifiState
    data object Off : WifiState
    data class Connected(
        val address: Inet4Address,
        val interfaceName: String?,
        /** The Wi-Fi network itself: every control socket is created from it so nothing leaves over cellular or a VPN. */
        val network: Network? = null,
        val prefixLength: Int = 24,
    ) : WifiState
}

/** The addresses of one Wi-Fi link, copied from [LinkProperties] so the choice can be tested. */
data class WifiLink(
    val interfaceName: String?,
    val addresses: List<InetAddress>,
    val network: Network? = null,
    val prefixLengths: Map<InetAddress, Int> = emptyMap(),
)

object WifiAddressPicker {
    /** The first usable IPv4 address of the Wi-Fi links, site-local ones first; [WifiState.Off] when none. */
    fun pick(links: Collection<WifiLink>): WifiState {
        val candidates = links.flatMap { link ->
            link.addresses.filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress && !it.isMulticastAddress }
                .map { link to it }
        }
        val best = candidates.firstOrNull { it.second.isSiteLocalAddress } ?: candidates.firstOrNull()
            ?: return WifiState.Off
        return WifiState.Connected(best.second, best.first.interfaceName, best.first.network, best.first.prefixLengths[best.second] ?: 24)
    }
}

/** Emits the Wi-Fi state while collected; the first value is [WifiState.Off] until the system reports a link. */
fun wifiStates(context: Context): Flow<WifiState> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val links = LinkedHashMap<Network, WifiLink>()
    fun publish() { trySend(WifiAddressPicker.pick(synchronized(links) { links.values.toList() })) }
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            synchronized(links) { links.getOrPut(network) { WifiLink(null, emptyList(), network) } }
            publish()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            synchronized(links) {
                links[network] = WifiLink(
                    linkProperties.interfaceName,
                    linkProperties.linkAddresses.map { it.address },
                    network,
                    linkProperties.linkAddresses.associate { it.address to it.prefixLength },
                )
            }
            publish()
        }

        override fun onLost(network: Network) {
            synchronized(links) { links.remove(network) }
            publish()
        }
    }
    trySend(WifiState.Off)
    val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
    manager.registerNetworkCallback(request, callback)
    awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
}.distinctUntilChanged()
