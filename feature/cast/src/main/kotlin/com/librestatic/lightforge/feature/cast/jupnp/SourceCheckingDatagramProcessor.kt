package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.LocationPolicy
import com.librestatic.lightforge.feature.cast.WifiState
import java.net.DatagramPacket
import java.net.InetAddress
import org.jupnp.model.UnsupportedDataException
import org.jupnp.model.message.IncomingDatagramMessage
import org.jupnp.model.message.OutgoingDatagramMessage
import org.jupnp.transport.spi.DatagramProcessor

/**
 * Drops SSDP datagrams before jUPnP acts on them: a LOCATION must be a plain-http address on the Wi-Fi subnet
 * that belongs to the datagram's sender, must come from a MediaRenderer announcement (or be a location already
 * followed), must not be one that was already refused, and one host may only ever make the phone follow
 * [maxLocationsPerSource] distinct locations. Everything is bounded, least-recently-used, and starts over with
 * each search, so a busy network cannot lock the TV out.
 */
internal class SourceCheckingDatagramProcessor(
    private val delegate: DatagramProcessor,
    private val wifi: WifiState.Connected,
    private val maxLocationsPerSource: Int = MAX_LOCATIONS_PER_SOURCE,
    private val rejected: RejectedAnnouncements = RejectedAnnouncements(),
    private val maxSources: Int = MAX_SOURCES,
) : DatagramProcessor {
    private val bySource = object : LinkedHashMap<String, MutableSet<String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableSet<String>>): Boolean =
            size > maxSources
    }

    @Throws(UnsupportedDataException::class)
    override fun read(receivedOnAddress: InetAddress, datagram: DatagramPacket): IncomingDatagramMessage<*> {
        val message = delegate.read(receivedOnAddress, datagram)
        val location = message.headers.getFirstHeader("LOCATION") ?: return message
        if (!LocationPolicy.isAcceptable(location, message.sourceAddress, wifi.address, wifi.prefixLength)) {
            throw UnsupportedDataException("LOCATION does not belong to the sender on the Wi-Fi subnet")
        }
        if (rejected.isRejected(location)) throw UnsupportedDataException("Location was refused recently")
        val source = message.sourceAddress.hostAddress.orEmpty()
        val relevant = listOf("NT", "ST", "USN").any { name ->
            message.headers.getFirstHeader(name)?.let(::isRendererRelated) == true
        }
        synchronized(bySource) {
            val known = bySource.getOrPut(source) { LinkedHashSet() }
            if (location in known) return message
            // Routers, printers and the like announce plenty; only renderers earn a descriptor fetch.
            if (!relevant) throw UnsupportedDataException("Not a media renderer announcement")
            if (known.size >= maxLocationsPerSource) throw UnsupportedDataException("Too many locations from one host")
            known.add(location)
        }
        return message
    }

    /** A new search starts from a clean slate. */
    fun reset() {
        synchronized(bySource) { bySource.clear() }
    }

    @Throws(UnsupportedDataException::class)
    override fun write(message: OutgoingDatagramMessage<*>): DatagramPacket = delegate.write(message)

    private fun isRendererRelated(value: String) =
        RELEVANT.any { value.contains(it, ignoreCase = true) }

    companion object {
        const val MAX_LOCATIONS_PER_SOURCE = 4
        const val MAX_SOURCES = 256
        private val RELEVANT = listOf("MediaRenderer", "AVTransport")
    }
}
