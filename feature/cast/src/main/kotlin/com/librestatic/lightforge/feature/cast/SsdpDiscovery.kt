package com.librestatic.lightforge.feature.cast

import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Minimal datagram abstraction so discovery can be tested without real multicast. */
interface SsdpSocket : AutoCloseable {
    fun send(data: ByteArray)

    /** Returns the next datagram, or null when [timeoutMs] elapses. */
    fun receive(timeoutMs: Int): SsdpPacket?
}

/** A received datagram and the address it came from (null only for fakes). */
class SsdpPacket(val data: ByteArray, val source: InetAddress?)

typealias SsdpSocketFactory = (NetworkInterface?) -> SsdpSocket

object MulticastSsdpSocketFactory : SsdpSocketFactory {
    override fun invoke(networkInterface: NetworkInterface?): SsdpSocket {
        val group = InetSocketAddress(InetAddress.getByName(SsdpParser.MULTICAST_HOST), SsdpParser.MULTICAST_PORT)
        val socket = MulticastSocket(null)
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(0))
            if (networkInterface != null) {
                socket.networkInterface = networkInterface
                socket.joinGroup(group, networkInterface)
            } else {
                socket.joinGroup(group, null)
            }
            socket.timeToLive = 2
        } catch (t: Throwable) {
            socket.close()
            throw t
        }
        return object : SsdpSocket {
            private val buffer = ByteArray(4096)

            override fun send(data: ByteArray) {
                socket.send(DatagramPacket(data, data.size, group))
            }

            override fun receive(timeoutMs: Int): SsdpPacket? {
                socket.soTimeout = timeoutMs
                val packet = DatagramPacket(buffer, buffer.size)
                return try {
                    socket.receive(packet)
                    SsdpPacket(packet.data.copyOf(packet.length), packet.address)
                } catch (_: SocketTimeoutException) {
                    null
                }
            }

            override fun close() = socket.close()
        }
    }
}

class SsdpDiscovery(
    private val networkInterface: NetworkInterface?,
    private val socketFactory: SsdpSocketFactory = MulticastSsdpSocketFactory,
    private val searchIntervalMs: Long = 4_000,
    private val receiveTimeoutMs: Int = 500,
) {
    /**
     * Cold flow of media-renderer announcements, bound to [networkInterface]. It sends an M-SEARCH on
     * collection and every [searchIntervalMs], and runs until the collector is cancelled.
     */
    fun discover(): Flow<SsdpAnnouncement> = flow {
        val socket = socketFactory(networkInterface)
        try {
            val search = SsdpParser.buildMSearch()
            var lastSearch = Long.MIN_VALUE
            while (true) {
                currentCoroutineContext().ensureActive()
                val now = System.nanoTime() / 1_000_000
                if (lastSearch == Long.MIN_VALUE || now - lastSearch >= searchIntervalMs) {
                    runCatching { socket.send(search) }
                    lastSearch = now
                }
                val packet = socket.receive(receiveTimeoutMs)
                if (packet == null) {
                    delay(1)
                    continue
                }
                val announcement = SsdpParser.parse(packet.data)?.copy(source = packet.source) ?: continue
                if (announcement.isMediaRenderer) emit(announcement)
            }
        } finally {
            socket.close()
        }
    }.flowOn(Dispatchers.IO)
}
