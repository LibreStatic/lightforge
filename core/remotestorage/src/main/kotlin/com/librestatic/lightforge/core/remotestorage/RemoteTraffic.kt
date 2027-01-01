package com.librestatic.lightforge.core.remotestorage

import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.LongAdder
import javax.net.SocketFactory
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ForwardingSink
import okio.ForwardingSource
import okio.buffer

/**
 * The bytes that one connection to a server sent and received, with what the protocol itself takes. [tell] is called
 * about once a second while there are any, and when it closes, from the thread that is using it: it has to be short.
 */
class RemoteTrafficCount(private val tell: () -> Unit = {}) {
    private val received = LongAdder()
    private val sent = LongAdder()
    private val sockets = AtomicInteger()
    @Volatile private var told = System.nanoTime()

    val receivedBytes: Long
        get() = received.sum()

    val sentBytes: Long
        get() = sent.sum()

    /** False when nothing of it is open, as far as it can be known. */
    val open: Boolean
        get() = sockets.get() > 0

    fun received(bytes: Long) {
        received.add(bytes)
        moved()
    }

    fun sent(bytes: Long) {
        sent.add(bytes)
        moved()
    }

    private fun moved() {
        val now = System.nanoTime()
        if (now - told < TellNanos) return
        told = now
        tell()
    }

    /** A socket of it, which can be one of several. */
    fun opened() {
        sockets.incrementAndGet()
    }

    fun closed() {
        sockets.decrementAndGet()
        tell()
    }

    internal fun done() = tell()

    private companion object {
        const val TellNanos = 1_000_000_000L
    }
}

/** Who counts what the backups do, which open their connections by themselves in several places. */
object RemoteTraffic {
    @Volatile var backups: ((connectionId: String) -> RemoteTrafficCount)? = null

    internal fun countBackup(connectionId: String, cancellation: RemoteCancellation) {
        backups?.let { cancellation.traffic = it(connectionId) }
    }
}

internal fun RemoteCancellation.newSocket(): Socket = traffic?.let(::CountedSocket) ?: Socket()

internal class CountedSocket(private val count: RemoteTrafficCount) : Socket() {
    private var ended = false

    init {
        count.opened()
    }

    override fun getInputStream(): InputStream =
        object : FilterInputStream(super.getInputStream()) {
            override fun read(): Int = super.read().also { if (it >= 0) count.received(1) }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                `in`.read(buffer, offset, length).also { if (it > 0) count.received(it.toLong()) }
        }

    override fun getOutputStream(): OutputStream =
        object : FilterOutputStream(super.getOutputStream()) {
            override fun write(byte: Int) {
                out.write(byte)
                count.sent(1)
            }

            // The one of the library writes one byte at a time.
            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                out.write(buffer, offset, length)
                count.sent(length.toLong())
            }
        }

    override fun close() {
        super.close()
        synchronized(this) { if (ended) return else ended = true }
        count.closed()
    }
}

/** For the libraries that connect the sockets by themselves. */
internal class CountedSockets(private val count: RemoteTrafficCount) : SocketFactory() {
    override fun createSocket(): Socket = CountedSocket(count)

    override fun createSocket(host: String, port: Int): Socket = createSocket(InetAddress.getByName(host), port)

    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket =
        createSocket(InetAddress.getByName(host), port, local, localPort)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket().apply { connect(java.net.InetSocketAddress(host, port)) }

    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
        createSocket().apply {
            bind(java.net.InetSocketAddress(local, localPort))
            connect(java.net.InetSocketAddress(host, port))
        }
}

/**
 * For HTTP under TLS. Android reads such a connection without going through its socket, so what is counted is what
 * goes inside, and what the protection adds is estimated.
 */
internal class CountedRequests(private val count: RemoteTrafficCount) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        count.sent(protected(request.headers.byteCount() + request.method.length + request.url.encodedPath.length + LineBytes))
        val counted = request.body?.let { request.newBuilder().method(request.method, Sent(it)).build() } ?: request
        val response = chain.proceed(counted)
        count.received(protected(response.headers.byteCount() + LineBytes))
        val body = response.body ?: return response
        return response.newBuilder().body(Received(body)).build()
    }

    private inner class Sent(private val body: RequestBody) : RequestBody() {
        override fun contentType(): MediaType? = body.contentType()

        override fun contentLength(): Long = body.contentLength()

        override fun isDuplex() = body.isDuplex()

        override fun isOneShot() = body.isOneShot()

        override fun writeTo(sink: BufferedSink) {
            val counted =
                object : ForwardingSink(sink) {
                    override fun write(source: Buffer, byteCount: Long) {
                        super.write(source, byteCount)
                        count.sent(protected(byteCount))
                    }
                }.buffer()
            body.writeTo(counted)
            counted.emit()
        }
    }

    private inner class Received(private val body: ResponseBody) : ResponseBody() {
        private val source =
            object : ForwardingSource(body.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long =
                    super.read(sink, byteCount).also { if (it > 0) count.received(protected(it)) }
            }.buffer()

        override fun contentType(): MediaType? = body.contentType()

        override fun contentLength(): Long = body.contentLength()

        override fun source(): BufferedSource = source
    }

    /** What the greeting of each connection takes. */
    val greetings =
        object : EventListener() {
            override fun secureConnectEnd(call: Call, handshake: Handshake?) {
                count.sent(GreetingSent)
                count.received(GreetingReceived)
            }
        }

    companion object {
        /** The first line, with its version and its end, and the empty one after the headers. */
        const val LineBytes = 16L
        const val GreetingSent = 1_000L
        const val GreetingReceived = 4_000L

        /** Each piece is of 16 KB at most, and takes 22 more. */
        fun protected(bytes: Long): Long = if (bytes <= 0) 0 else bytes + (bytes + PieceBytes - 1) / PieceBytes * 22

        private const val PieceBytes = 16 * 1024L
    }
}
