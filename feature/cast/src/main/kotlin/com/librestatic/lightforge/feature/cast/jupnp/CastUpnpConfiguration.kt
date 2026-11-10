package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.LanHttpClient
import com.librestatic.lightforge.feature.cast.WifiState
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import org.jupnp.UpnpServiceConfiguration
import org.jupnp.binding.xml.DeviceDescriptorBinder
import org.jupnp.binding.xml.RecoveringUDA10DeviceDescriptorBinderImpl
import org.jupnp.binding.xml.ServiceDescriptorBinder
import org.jupnp.binding.xml.UDA10ServiceDescriptorBinderImpl
import org.jupnp.binding.xml.DescriptorBindingException
import org.jupnp.model.meta.Device
import org.jupnp.model.meta.Service
import org.jupnp.model.Namespace
import org.jupnp.model.message.UpnpHeaders
import org.jupnp.model.meta.RemoteDeviceIdentity
import org.jupnp.model.meta.RemoteService
import org.jupnp.model.types.ServiceType
import org.jupnp.model.types.UDAServiceType
import org.jupnp.transport.impl.DatagramIOConfigurationImpl
import org.jupnp.transport.impl.DatagramIOImpl
import org.jupnp.transport.impl.DatagramProcessorImpl
import org.jupnp.transport.impl.GENAEventProcessorImpl
import org.jupnp.transport.impl.MulticastReceiverConfigurationImpl
import org.jupnp.transport.impl.MulticastReceiverImpl
import org.jupnp.transport.impl.SOAPActionProcessorImpl
import org.jupnp.transport.spi.AbstractStreamClientConfiguration
import org.jupnp.transport.spi.DatagramIO
import org.jupnp.transport.spi.DatagramProcessor
import org.jupnp.transport.spi.GENAEventProcessor
import org.jupnp.transport.spi.MulticastReceiver
import org.jupnp.transport.spi.NetworkAddressFactory
import org.jupnp.transport.spi.SOAPActionProcessor
import org.jupnp.transport.spi.StreamClient
import org.jupnp.transport.spi.StreamServer

/**
 * jUPnP configured as a control point only: no Jetty/servlet transport (that is what DefaultUpnpServiceConfiguration
 * would pull in), no listening stream server, HTTP out through [LanStreamClient], addresses limited to Wi-Fi.
 */
internal class CastUpnpConfiguration(
    private val wifi: WifiState.Connected,
    private val socketFactory: SocketFactory = wifi.network?.socketFactory ?: SocketFactory.getDefault(),
    /** Descriptor locations already refused; shared with the engine, which fills it, and with discovery, which reads it. */
    val rejected: RejectedAnnouncements = RejectedAnnouncements(),
) : UpnpServiceConfiguration {
    private val datagramProcessor = SourceCheckingDatagramProcessor(DatagramProcessorImpl(), wifi, rejected = rejected)

    /** Forgets what discovery has seen so far; a new search starts from a clean slate. */
    fun newSearch() = datagramProcessor.reset()
    private val soapProcessor = SOAPActionProcessorImpl()
    private val genaProcessor = GENAEventProcessorImpl()
    private val deviceBinder = GuardedDeviceDescriptorBinder()
    private val serviceBinder = GuardedServiceDescriptorBinder()
    private val namespace = Namespace()

    // Long-running tasks (receivers, datagram IO, maintenance): a handful for one interface, never queued behind
    // each other (a direct hand-off), and refused rather than multiplied beyond MAX_LONG_RUNNING_THREADS.
    private val longRunning: ExecutorService = ThreadPoolExecutor(
        0, MAX_LONG_RUNNING_THREADS, 30, TimeUnit.SECONDS, SynchronousQueue(), daemonThreads("upnp-io"),
        ThreadPoolExecutor.AbortPolicy(),
    )

    // Registry listener callbacks: short, bounded, dropped when a flood outpaces them.
    private val listeners: ExecutorService = ThreadPoolExecutor(
        1, 2, 30, TimeUnit.SECONDS, ArrayBlockingQueue(ASYNC_QUEUE), daemonThreads("upnp-listener"),
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    // Description fetches and discovery handling: bounded so a flood of announcements cannot spawn threads.
    private val asyncProtocols: ExecutorService = ThreadPoolExecutor(
        2, MAX_ASYNC_THREADS, 30, TimeUnit.SECONDS, ArrayBlockingQueue(ASYNC_QUEUE), daemonThreads("upnp-async"),
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    // Control actions: a ThreadPoolExecutor only grows past its core size when the queue is full, so core and
    // maximum are the same and the queue is bounded; a burst beyond that is rejected, not queued without limit.
    private val syncProtocols: ExecutorService = ThreadPoolExecutor(
        MAX_SYNC_THREADS, MAX_SYNC_THREADS, 30, TimeUnit.SECONDS, ArrayBlockingQueue(SYNC_QUEUE), daemonThreads("upnp-sync"),
        ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    private val streamClientConfiguration = object : AbstractStreamClientConfiguration(syncProtocols, TIMEOUT_SECONDS) {}

    override fun createNetworkAddressFactory(): NetworkAddressFactory = WifiNetworkAddressFactory.create(wifi)
    override fun getDatagramProcessor(): DatagramProcessor = datagramProcessor
    override fun getSoapActionProcessor(): SOAPActionProcessor = soapProcessor
    override fun getGenaEventProcessor(): GENAEventProcessor = genaProcessor

    override fun createStreamClient(): StreamClient<*> =
        LanStreamClient(LanHttpClient(socketFactory), wifi, streamClientConfiguration)

    override fun createMulticastReceiver(networkAddressFactory: NetworkAddressFactory): MulticastReceiver<*> =
        MulticastReceiverImpl(
            MulticastReceiverConfigurationImpl(networkAddressFactory.multicastGroup, networkAddressFactory.multicastPort),
        )

    override fun createDatagramIO(networkAddressFactory: NetworkAddressFactory): DatagramIO<*> =
        DatagramIOImpl(DatagramIOConfigurationImpl())

    override fun createStreamServer(networkAddressFactory: NetworkAddressFactory): StreamServer<*> = NoopStreamServer()

    override fun getMulticastReceiverExecutor(): Executor = longRunning
    override fun getDatagramIOExecutor(): Executor = longRunning
    override fun getStreamServerExecutorService(): ExecutorService = longRunning
    override fun getDeviceDescriptorBinderUDA10(): DeviceDescriptorBinder = deviceBinder
    override fun getServiceDescriptorBinderUDA10(): ServiceDescriptorBinder = serviceBinder

    /** Only the services a cast needs are described; everything else a device offers is never fetched. */
    override fun getExclusiveServiceTypes(): Array<ServiceType> = EXCLUSIVE_TYPES

    override fun getRegistryMaintenanceIntervalMillis(): Int = 2_000
    override fun getAliveIntervalMillis(): Int = 0
    override fun isReceivedSubscriptionTimeoutIgnored(): Boolean = false
    override fun getRemoteDeviceMaxAgeSeconds(): Int? = null
    override fun getDescriptorRetrievalHeaders(identity: RemoteDeviceIdentity): UpnpHeaders? = null
    override fun getEventSubscriptionHeaders(service: RemoteService): UpnpHeaders? = null
    override fun getAsyncProtocolExecutor(): Executor = asyncProtocols
    override fun getSyncProtocolExecutorService(): ExecutorService = syncProtocols
    override fun getNamespace(): Namespace = namespace
    override fun getRegistryMaintainerExecutor(): Executor = longRunning
    override fun getRegistryListenerExecutor(): Executor = listeners
    override fun getRemoteListenerExecutor(): Executor = longRunning

    override fun shutdown() {
        asyncProtocols.shutdownNow()
        syncProtocols.shutdownNow()
        longRunning.shutdownNow()
        listeners.shutdownNow()
    }

    private fun daemonThreads(prefix: String): ThreadFactory {
        val counter = AtomicInteger()
        return ThreadFactory { r -> Thread(r, "$prefix-${counter.incrementAndGet()}").apply { isDaemon = true } }
    }

    companion object {
        const val MAX_ASYNC_THREADS = 8
        const val ASYNC_QUEUE = 64
        const val MAX_SYNC_THREADS = 4
        const val SYNC_QUEUE = 64
        const val MAX_LONG_RUNNING_THREADS = 12
        const val TIMEOUT_SECONDS = 10

        val EXCLUSIVE_TYPES: Array<ServiceType> = arrayOf(
            UDAServiceType("AVTransport", 1),
            UDAServiceType("RenderingControl", 1),
        )
    }
}

/**
 * jUPnP's XML binders catch only Exception, so a document that still managed to overflow the DOM builder's stack
 * would kill the process. [LanStreamClient] already refuses deep documents; this is the backstop.
 */
internal class GuardedDeviceDescriptorBinder : RecoveringUDA10DeviceDescriptorBinderImpl() {
    override fun <D : Device<*, *, *>> describe(undescribedDevice: D, descriptorXml: String?): D = try {
        super.describe(undescribedDevice, descriptorXml)
    } catch (e: StackOverflowError) {
        throw DescriptorBindingException("Device description nested too deeply", e)
    }
}

internal class GuardedServiceDescriptorBinder : UDA10ServiceDescriptorBinderImpl() {
    override fun <S : Service<*, *>> describe(undescribedService: S, descriptorXml: String?): S = try {
        super.describe(undescribedService, descriptorXml)
    } catch (e: StackOverflowError) {
        throw DescriptorBindingException("Service description nested too deeply", e)
    }
}
