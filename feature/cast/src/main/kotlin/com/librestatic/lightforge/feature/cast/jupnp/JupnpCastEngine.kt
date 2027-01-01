package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.DeviceList
import com.librestatic.lightforge.feature.cast.MulticastLockHolder
import com.librestatic.lightforge.feature.cast.RendererControl
import com.librestatic.lightforge.feature.cast.RendererDevice
import com.librestatic.lightforge.feature.cast.ServiceEndpoint
import com.librestatic.lightforge.feature.cast.WifiState
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jupnp.UpnpService
import org.jupnp.UpnpServiceConfiguration
import org.jupnp.UpnpServiceImpl
import org.jupnp.model.message.IncomingDatagramMessage
import org.jupnp.model.message.header.UDADeviceTypeHeader
import org.jupnp.model.meta.RemoteDevice
import org.jupnp.model.types.UDADeviceType
import org.jupnp.model.types.UDAServiceType
import org.jupnp.protocol.ProtocolFactory
import org.jupnp.protocol.ProtocolFactoryImpl
import org.jupnp.registry.DefaultRegistryListener
import org.jupnp.registry.Registry

/**
 * The cast feature's UPnP engine: owns one jUPnP [UpnpService] used as a control point, turns the renderers
 * it admits into [RendererDevice]s, and hands out [RendererControl]s for them. It lives while the Cast sheet
 * searches and, once a cast starts, for the whole session (the foreground service takes it over).
 */
internal class JupnpCastEngine(
    private val wifi: WifiState.Connected,
    private val configuration: UpnpServiceConfiguration = CastUpnpConfiguration(wifi),
    private val multicastLock: MulticastLockHolder? = null,
    private val admission: RendererAdmission = RendererAdmission(wifi),
    private val serviceFactory: (UpnpServiceConfiguration) -> UpnpService = ::startService,
    private val rejected: RejectedAnnouncements = (configuration as? CastUpnpConfiguration)?.rejected ?: RejectedAnnouncements(),
) : AutoCloseable {
    private val deviceList = DeviceList()
    private val admitted = ConcurrentHashMap<String, RemoteDevice>()
    private val _devices = MutableStateFlow<List<RendererDevice>>(emptyList())
    val devices: StateFlow<List<RendererDevice>> = _devices.asStateFlow()

    @Volatile private var service: UpnpService? = null
    @Volatile private var closed = false

    private val listener = object : DefaultRegistryListener() {
        override fun remoteDeviceAdded(registry: Registry, device: RemoteDevice) = admit(registry, device)
        override fun remoteDeviceUpdated(registry: Registry, device: RemoteDevice) = admit(registry, device)
        override fun remoteDeviceRemoved(registry: Registry, device: RemoteDevice) {
            val key = keyOf(device.identity.udn.toString())
            if (admitted.remove(key, device)) {
                synchronized(deviceList) { deviceList.remove(key) }
                publish()
            }
        }
    }

    /** Starts the UPnP stack and the first search. Throws [SecurityException] or [IOException] when the network is unusable. */
    @Synchronized
    fun start() {
        check(service == null && !closed) { "Engine already started or closed" }
        multicastLock?.acquire()
        try {
            val started = serviceFactory(configuration)
            service = started
            started.registry.addListener(listener)
            started.registry.remoteDevices.forEach { admit(started.registry, it) }
            search()
        } catch (e: RuntimeException) {
            close()
            throw translate(e)
        }
    }

    /** Asks renderers on the network to announce themselves. */
    fun search() {
        (configuration as? CastUpnpConfiguration)?.newSearch()
        searchAgain()
    }

    /** Repeats the question within the same search: what discovery already saw and limited stays as it is. */
    fun searchAgain() {
        service?.controlPoint?.search(UDADeviceTypeHeader(UDADeviceType("MediaRenderer", 1)))
    }

    /** Discovery is over (a cast started or the sheet closed): multicast is no longer needed, control still works. */
    fun stopSearching() {
        multicastLock?.release()
    }

    /** A control for an admitted [device]; fails when the renderer is gone. */
    fun control(device: RendererDevice): RendererControl {
        val remote = admitted[keyOf(device.udn)] ?: throw IOException("Renderer is no longer available")
        val services = remote.findServices()
        val av = services.firstOrNull { it.serviceType.implementsVersion(AV_TRANSPORT) }
            ?: throw IOException("Renderer has no AVTransport service")
        val rc = services.firstOrNull { it.serviceType.implementsVersion(RENDERING_CONTROL) }
        val controlPoint = service?.controlPoint ?: throw IOException("UPnP engine is stopped")
        return JupnpRendererControl(ActionRunner { controlPoint.execute(it) }, av, rc)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        multicastLock?.release()
        val s = service
        service = null
        if (s != null) {
            runCatching { s.registry.removeListener(listener) }
            runCatching { if (s is UpnpServiceImpl) s.deactivate() else s.shutdown() }
        } else {
            runCatching { configuration.shutdown() }
        }
        admitted.clear()
        synchronized(deviceList) { deviceList.clear() }
        _devices.value = emptyList()
    }

    private fun admit(registry: Registry, device: RemoteDevice) {
        if (closed) return
        val candidate = runCatching { RendererAdmission.candidateOf(device) }.getOrNull()
        val key = keyOf(device.identity.udn.toString())
        val verdict = if (candidate == null) {
            Admission.Rejected("Unreadable device")
        } else {
            admission.check(candidate, admitted.size, admitted.containsKey(key))
        }
        if (verdict is Admission.Rejected) {
            admitted.remove(key)
            // Removing the device would let its next announcement trigger another description fetch.
            runCatching { rejected.remember(device.identity.descriptorURL.toString()) }
            runCatching { registry.removeDevice(device) }
            return
        }
        val renderer = toRenderer(device) ?: return
        admitted[key] = device
        if (synchronized(deviceList) { deviceList.add(renderer) }) publish()
    }

    private fun toRenderer(device: RemoteDevice): RendererDevice? {
        val services = device.findServices()
        val av = services.firstOrNull { it.serviceType.implementsVersion(AV_TRANSPORT) } ?: return null
        val rc = services.firstOrNull { it.serviceType.implementsVersion(RENDERING_CONTROL) }
        fun endpoint(s: org.jupnp.model.meta.RemoteService): ServiceEndpoint? {
            val owner = s.device ?: device
            val control = runCatching { owner.normalizeURI(s.controlURI) }.getOrNull() ?: return null
            val event = s.eventSubscriptionURI?.let { runCatching { owner.normalizeURI(it) }.getOrNull() }
            return ServiceEndpoint(s.serviceType.toString(), control.toString(), event?.toString())
        }
        val avEndpoint = endpoint(av) ?: return null
        val udn = device.identity.udn.toString()
        return RendererDevice(
            friendlyName = device.details?.friendlyName?.takeIf { it.isNotBlank() }
                ?: device.details?.modelDetails?.modelName?.takeIf { it.isNotBlank() }
                ?: udn,
            udn = udn,
            manufacturer = device.details?.manufacturerDetails?.manufacturer?.takeIf { it.isNotBlank() },
            modelName = device.details?.modelDetails?.modelName?.takeIf { it.isNotBlank() },
            location = device.identity.descriptorURL.toString(),
            avTransport = avEndpoint,
            renderingControl = rc?.let(::endpoint),
        )
    }

    private fun publish() {
        _devices.value = synchronized(deviceList) { deviceList.devices }
    }

    private fun keyOf(udn: String) = udn.lowercase()

    private fun translate(e: RuntimeException): Exception {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is SecurityException) return cause
            cause = cause.cause?.takeIf { it !== cause }
        }
        return IOException(e.message ?: "UPnP failed to start", e)
    }

    companion object {
        private val AV_TRANSPORT = UDAServiceType("AVTransport", 1)
        private val RENDERING_CONTROL = UDAServiceType("RenderingControl", 1)

        /** Starts jUPnP without its initial ssdp:all search; only MediaRenderers are searched for. */
        fun startService(configuration: UpnpServiceConfiguration): UpnpService {
            val service = CastUpnpService(configuration)
            service.activate(UpnpServiceImpl.Config(initialSearchEnabled = false))
            return service
        }
    }
}

/** jUPnP's service with [CastProtocolFactory] in place of its own. */
internal class CastUpnpService(configuration: UpnpServiceConfiguration) : UpnpServiceImpl(configuration) {
    override fun createProtocolFactory(): ProtocolFactory = CastProtocolFactory(this)
}

/**
 * With exclusive service types set, jUPnP drops every announcement that does not name one of those services,
 * and that includes the MediaRenderer answers this app searches for: no TV was ever described. The datagrams
 * were already checked by [SourceCheckingDatagramProcessor], so all that reach this point are followed; the
 * exclusive types keep limiting which services are fetched.
 */
internal class CastProtocolFactory(service: UpnpService) : ProtocolFactoryImpl(service) {
    public override fun isSupportedServiceAdvertisement(message: IncomingDatagramMessage<*>): Boolean = true
}
