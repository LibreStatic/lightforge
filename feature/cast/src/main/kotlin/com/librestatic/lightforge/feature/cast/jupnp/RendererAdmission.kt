package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.Ipv4
import com.librestatic.lightforge.feature.cast.LocationPolicy
import com.librestatic.lightforge.feature.cast.WifiState
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import org.jupnp.model.meta.RemoteDevice
import org.jupnp.model.types.UDAServiceType

/** What admission looks at, taken from a jUPnP [RemoteDevice] after its descriptions were fetched. */
internal data class RendererCandidate(
    val udn: String,
    val descriptorUrl: URL?,
    /** The local address the discovery datagram arrived on. */
    val discoveredOn: InetAddress?,
    val hasAvTransport: Boolean,
    /** Control and event URLs of every service, exactly as jUPnP will call them. */
    val serviceUrls: List<URL>,
    /** True when a service URL could not be resolved at all. */
    val hasUnresolvableUrl: Boolean = false,
)

internal sealed interface Admission {
    data object Accepted : Admission
    data class Rejected(val reason: String) : Admission
}

/**
 * Last line of defence behind the datagram and stream-client checks: a renderer is listed only if it has
 * AVTransport, its descriptor sits on the Wi-Fi subnet, and every service URL it advertises is plain http on
 * the same host as that descriptor. At most [maxDevices] renderers are kept.
 */
internal class RendererAdmission(
    private val wifi: WifiState.Connected,
    private val maxDevices: Int = MAX_DEVICES,
) {
    fun check(candidate: RendererCandidate, admittedCount: Int, alreadyAdmitted: Boolean): Admission {
        if (!alreadyAdmitted && admittedCount >= maxDevices) return Admission.Rejected("Too many devices")
        if (!candidate.hasAvTransport) return Admission.Rejected("No AVTransport service")
        val descriptor = candidate.descriptorUrl ?: return Admission.Rejected("No descriptor URL")
        val host = httpHost(descriptor) ?: return Admission.Rejected("Descriptor is not plain http")
        val address = Ipv4.parse(host) ?: return Admission.Rejected("Descriptor host is not an IPv4 address")
        if (address == wifi.address) return Admission.Rejected("Descriptor points at this phone")
        if (!LocationPolicy.sameSubnet(address, wifi.address, wifi.prefixLength)) {
            return Admission.Rejected("Descriptor host is outside the Wi-Fi subnet")
        }
        candidate.discoveredOn?.let {
            if (!LocationPolicy.sameSubnet(address, it, wifi.prefixLength)) {
                return Admission.Rejected("Descriptor host is not on the network it was discovered on")
            }
        }
        if (candidate.hasUnresolvableUrl) return Admission.Rejected("Service URL cannot be resolved")
        if (candidate.serviceUrls.isEmpty()) return Admission.Rejected("No service URLs")
        for (url in candidate.serviceUrls) {
            val serviceHost = httpHost(url) ?: return Admission.Rejected("Service URL is not plain http")
            if (!serviceHost.equals(host, ignoreCase = true)) return Admission.Rejected("Service URL is on another host")
        }
        return Admission.Accepted
    }

    private fun httpHost(url: URL): String? {
        if (url.protocol.lowercase(Locale.ROOT) != "http" || url.userInfo != null) return null
        return url.host?.takeIf { it.isNotEmpty() }
    }

    companion object {
        const val MAX_DEVICES = 64

        private val AV_TRANSPORT = UDAServiceType("AVTransport", 1)

        fun candidateOf(device: RemoteDevice): RendererCandidate {
            val services = device.findServices()
            val urls = ArrayList<URL>()
            var unresolvable = false
            fun resolve(owner: RemoteDevice, uri: java.net.URI?) {
                if (uri == null) return
                val url = runCatching { owner.normalizeURI(uri) }.getOrNull()
                if (url == null) unresolvable = true else urls.add(url)
            }
            for (service in services) {
                val owner = service.device ?: device
                resolve(owner, service.controlURI)
                resolve(owner, service.eventSubscriptionURI)
            }
            return RendererCandidate(
                udn = device.identity.udn.toString(),
                descriptorUrl = device.identity.descriptorURL,
                discoveredOn = device.identity.discoveredOnLocalAddress,
                hasAvTransport = services.any { it.serviceType.implementsVersion(AV_TRANSPORT) },
                serviceUrls = urls,
                hasUnresolvableUrl = unresolvable,
            )
        }
    }
}
