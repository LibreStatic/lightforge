package com.librestatic.lightforge.feature.cast

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Something a renderer can fetch over HTTP. Content URIs, files or transcoded JPEGs plug in here. */
interface CastSource {
    val mimeType: String

    /** Total size in bytes, or null when unknown (range requests are then not offered). */
    val length: Long?

    /** Hook to do slow work (e.g. transcoding) before the URL is handed to the renderer. */
    suspend fun prepare() {}

    /** Opens the content from [offset], limited to [length] bytes when non-null. */
    @Throws(IOException::class)
    fun openStream(offset: Long, length: Long?): InputStream

    /** Called when the item is unregistered; sources that own temporary files delete them here. */
    fun release() {}
}

/** Registers sources under unguessable URLs. */
interface CastRegistry {
    fun register(source: CastSource, fileName: String? = null): URL
    fun unregister(url: URL)
}

class TranscodeFailedException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Tiny HTTP/1.1 file server for renderers. It listens only on [bindAddress] (the Wi-Fi interface address,
 * never the wildcard address) and serves each registered item under a random 128-bit token path.
 */
class CastMediaServer(
    private val bindAddress: InetAddress,
    private val maxConnections: Int = 8,
    private val readTimeoutMs: Int = 15_000,
    /** A paused TV stops reading without closing; cutting it off sooner makes it fail when playback goes on. */
    private val writeTimeoutMs: Int = 60 * 60_000,
    /** When every connection is taken, one that has not been read for this long gives way to a new one. */
    private val idleBeforeEvictionMs: Long = 2_000,
    private val headerDeadlineMs: Long = 10_000,
    private val maxHeaderBytes: Int = 16 * 1024,
) : CastRegistry, Closeable {
    private val sources = ConcurrentHashMap<String, CastSource>()
    private val active = AtomicInteger(0)
    private val random = SecureRandom()
    private val executor: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "cast-http").apply { isDaemon = true }
    }

    /** A live client connection; [writeStartedAt] is non-zero while a write is blocked, for the watchdog. */
    private class Conn(val socket: Socket) {
        @Volatile var token: String? = null
        @Volatile var writeStartedAt = 0L
    }

    private val connections: MutableSet<Conn> = ConcurrentHashMap.newKeySet()
    private val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "cast-http-watchdog").apply { isDaemon = true }
    }

    /** Once set, only this address may connect (the selected renderer). */
    @Volatile private var allowedClient: InetAddress? = null

    fun restrictTo(address: InetAddress) {
        allowedClient = address
    }

    @Volatile private var server: ServerSocket? = null

    @Volatile private var closed = false

    val port: Int get() = server?.localPort ?: -1

    @Synchronized
    fun start(): Int {
        check(!closed) { "closed" }
        server?.let { return it.localPort }
        val ss = ServerSocket(0, 16, bindAddress)
        server = ss
        executor.execute { acceptLoop(ss) }
        val period = (writeTimeoutMs / 4L).coerceIn(50L, 5_000L)
        watchdog.scheduleWithFixedDelay(::reapStalledWrites, period, period, java.util.concurrent.TimeUnit.MILLISECONDS)
        return ss.localPort
    }

    override fun register(source: CastSource, fileName: String?): URL {
        val port = start()
        val bytes = ByteArray(16).also(random::nextBytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        sources[token] = source
        val name = fileName?.let { sanitizeName(it) }?.takeIf { it.isNotEmpty() }
        val host = bindAddress.hostAddress.substringBefore('%')
        val hostPart = if (host.contains(':')) "[$host]" else host
        return URL("http://$hostPart:$port/$token" + (name?.let { "/$it" } ?: ""))
    }

    override fun unregister(url: URL) {
        val token = url.path.trimStart('/').substringBefore('/')
        sources.remove(token)?.let { runCatching { it.release() } }
        connections.filter { it.token == token }.forEach { abort(it.socket) }
    }

    private fun reapStalledWrites() {
        val now = System.nanoTime()
        for (c in connections) {
            val started = c.writeStartedAt
            if (started != 0L && (now - started) / 1_000_000 > writeTimeoutMs) abort(c.socket)
        }
    }

    /** After several jumps a TV can leave old connections open and unread; the oldest one makes room. */
    private fun evictIdlest() {
        val now = System.nanoTime()
        val idlest = connections
            .mapNotNull { c -> c.writeStartedAt.takeIf { it != 0L }?.let { c to now - it } }
            .maxByOrNull { it.second } ?: return
        if (idlest.second / 1_000_000 < idleBeforeEvictionMs) return
        abort(idlest.first.socket)
        // Its thread notices the closed socket and frees the place.
        var checks = 0
        while (active.get() >= maxConnections && checks++ < 20) Thread.sleep(10)
    }

    /** Resets the connection so a peer that stopped reading cannot keep buffered data alive. */
    private fun abort(socket: Socket) {
        runCatching { socket.setSoLinger(true, 0) }
        runCatching { socket.close() }
    }

    @Synchronized
    override fun close() {
        closed = true
        sources.values.forEach { runCatching { it.release() } }
        sources.clear()
        runCatching { server?.close() }
        server = null
        connections.forEach { abort(it.socket) }
        connections.clear()
        watchdog.shutdownNow()
        executor.shutdownNow()
    }

    private fun sanitizeName(name: String): String =
        name.map { if (it.isLetterOrDigit() || it in "._-") it else '_' }.joinToString("").take(80)

    private fun acceptLoop(ss: ServerSocket) {
        while (!closed && !ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: IOException) {
                return
            }
            val allowed = allowedClient
            if (allowed != null && client.inetAddress != allowed) {
                runCatching { client.close() }
                continue
            }
            if (active.get() >= maxConnections) evictIdlest()
            if (active.incrementAndGet() > maxConnections) {
                active.decrementAndGet()
                runCatching {
                    respond(client.getOutputStream(), 503, "Service Unavailable", emptyMap(), "Busy")
                }
                runCatching { client.close() }
                continue
            }
            try {
                val conn = Conn(client)
                connections += conn
                executor.execute {
                    try {
                        handle(conn)
                    } finally {
                        connections -= conn
                        runCatching { client.close() }
                        active.decrementAndGet()
                    }
                }
            } catch (_: Exception) {
                active.decrementAndGet()
                connections.removeAll { it.socket === client }
                runCatching { client.close() }
            }
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    /** Marks a write as in progress so the watchdog can close a connection whose peer stopped reading. */
    private class WatchedOutput(private val inner: OutputStream, private val conn: Conn) : OutputStream() {
        private inline fun <T> watched(block: () -> T): T {
            conn.writeStartedAt = System.nanoTime()
            try {
                return block()
            } finally {
                conn.writeStartedAt = 0L
            }
        }

        override fun write(b: Int) = watched { inner.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = watched { inner.write(b, off, len) }
        override fun flush() = watched { inner.flush() }
    }

    private fun handle(conn: Conn) {
        val socket = conn.socket
        try {
            socket.soTimeout = readTimeoutMs
            socket.tcpNoDelay = true
            val out = WatchedOutput(socket.getOutputStream(), conn)
            val request = try {
                readRequest(socket, BufferedInputStream(socket.getInputStream(), 4096))
            } catch (_: BadRequest) {
                respond(out, 400, "Bad Request", emptyMap(), "Bad request")
                return
            } catch (_: IOException) {
                return
            }
            serve(request, out, conn)
        } catch (_: SocketException) {
        } catch (_: IOException) {
        }
    }

    private class BadRequest : Exception()

    private fun readRequest(socket: Socket, input: InputStream): Request {
        val deadline = System.nanoTime() + headerDeadlineMs * 1_000_000
        val budget = intArrayOf(maxHeaderBytes)
        val requestLine = readLine(socket, input, deadline, budget) ?: throw BadRequest()
        val parts = requestLine.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw BadRequest()
        val headers = HashMap<String, String>()
        var count = 0
        while (true) {
            val line = readLine(socket, input, deadline, budget) ?: throw BadRequest()
            if (line.isEmpty()) break
            if (++count > MAX_HEADERS) throw BadRequest()
            val idx = line.indexOf(':')
            if (idx <= 0) throw BadRequest()
            headers[line.substring(0, idx).trim().lowercase(Locale.ROOT)] = line.substring(idx + 1).trim()
        }
        return Request(parts[0].uppercase(Locale.ROOT), parts[1], headers)
    }

    /** Reads a CRLF/LF line, bounded to [MAX_LINE] bytes; null at EOF before any byte or on overflow. */
    private fun readLine(socket: Socket, input: InputStream, deadline: Long, budget: IntArray): String? {
        val sb = StringBuilder()
        while (true) {
            // The header block as a whole has a deadline and a byte cap, so a slow or endless sender is dropped.
            val left = (deadline - System.nanoTime()) / 1_000_000
            if (left <= 0 || --budget[0] < 0) throw BadRequest()
            socket.soTimeout = minOf(readTimeoutMs.toLong(), left).toInt().coerceAtLeast(1)
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else throw BadRequest()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length >= MAX_LINE) throw BadRequest()
            sb.append(b.toChar())
        }
    }

    private fun serve(request: Request, out: OutputStream, conn: Conn) {
        val head = request.method == "HEAD"
        if (request.method != "GET" && !head) {
            respond(out, 405, "Method Not Allowed", mapOf("Allow" to "GET, HEAD"), "Method not allowed")
            return
        }
        val rawPath = request.path.substringBefore('?')
        if (!rawPath.startsWith("/")) {
            respond(out, 400, "Bad Request", emptyMap(), "Bad request")
            return
        }
        if (rawPath.contains("..") || rawPath.contains("%2e", ignoreCase = true) || rawPath.contains('\\')) {
            respond(out, 403, "Forbidden", emptyMap(), "Forbidden")
            return
        }
        val token = rawPath.trimStart('/').substringBefore('/')
        val source = sources[token]
        if (source == null) {
            respond(out, 404, "Not Found", emptyMap(), "Not found")
            return
        }
        conn.token = token
        val total = source.length
        var start = 0L
        var count: Long? = total
        var status = 200
        val extra = LinkedHashMap<String, String>()
        extra["Content-Type"] = source.mimeType
        if (total != null) extra["Accept-Ranges"] = "bytes"
        val range = request.headers["range"]?.let { parseRange(it, total) }
        when (range) {
            is RangeResult.Unsatisfiable -> {
                respond(out, 416, "Range Not Satisfiable", mapOf("Content-Range" to "bytes */${range.total}"), "Range not satisfiable")
                return
            }
            is RangeResult.Satisfiable -> {
                status = 206
                start = range.start
                count = range.end - range.start + 1
                extra["Content-Range"] = "bytes ${range.start}-${range.end}/${range.total}"
            }
            null -> {}
        }
        count?.let { extra["Content-Length"] = it.toString() }
        extra["transferMode.dlna.org"] = DlnaFeatures.transferMode(source.mimeType)
        extra["contentFeatures.dlna.org"] = DlnaFeatures.contentFeatures(source.mimeType, lengthKnown = total != null)
        val stream = if (head) {
            null
        } else {
            try {
                source.openStream(start, count)
            } catch (_: IOException) {
                respond(out, 500, "Internal Server Error", emptyMap(), "Cannot open source")
                return
            }
        }
        try {
            writeHead(out, status, if (status == 206) "Partial Content" else "OK", extra)
            if (stream != null) {
                val buf = ByteArray(64 * 1024)
                var remaining = count ?: Long.MAX_VALUE
                while (remaining > 0) {
                    val n = stream.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
            }
            out.flush()
        } finally {
            runCatching { stream?.close() }
        }
    }

    private fun writeHead(out: OutputStream, code: Int, reason: String, headers: Map<String, String>) {
        val sb = StringBuilder("HTTP/1.1 $code $reason\r\n")
        sb.append("Date: ").append(httpDate()).append("\r\n")
        sb.append("Server: Lightforge/1.0 UPnP/1.0\r\n")
        sb.append("Connection: close\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun respond(out: OutputStream, code: Int, reason: String, headers: Map<String, String>, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        writeHead(
            out,
            code,
            reason,
            linkedMapOf("Content-Type" to "text/plain; charset=utf-8", "Content-Length" to body.size.toString()) + headers,
        )
        out.write(body)
        out.flush()
    }

    private fun httpDate(): String =
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("GMT") }
            .format(Date())

    sealed interface RangeResult {
        data class Satisfiable(val start: Long, val end: Long, val total: Long) : RangeResult
        data class Unsatisfiable(val total: Long) : RangeResult
    }

    companion object {
        private const val MAX_LINE = 8192
        private const val MAX_HEADERS = 64

        /**
         * Parses a single `bytes=` range against [total]. Returns null (serve the whole body) when the header is
         * absent-equivalent: unknown length, other units, multiple ranges or invalid syntax.
         */
        fun parseRange(header: String, total: Long?): RangeResult? {
            if (total == null) return null
            val spec = header.trim().takeIf { it.lowercase(Locale.ROOT).startsWith("bytes=") }?.substring(6)?.trim()
                ?: return null
            if (spec.contains(',')) return null
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val a = spec.substring(0, dash).trim()
            val b = spec.substring(dash + 1).trim()
            if (a.isEmpty()) {
                val n = b.toLongOrNull()?.takeIf { it >= 0 } ?: return null
                if (n == 0L || total == 0L) return RangeResult.Unsatisfiable(total)
                return RangeResult.Satisfiable(maxOf(0, total - n), total - 1, total)
            }
            val s = a.toLongOrNull()?.takeIf { it >= 0 } ?: return null
            val e = if (b.isEmpty()) total - 1 else (b.toLongOrNull()?.takeIf { it >= 0 } ?: return null)
            if (b.isNotEmpty() && e < s) return null
            if (s >= total) return RangeResult.Unsatisfiable(total)
            return RangeResult.Satisfiable(s, minOf(e, total - 1), total)
        }
    }
}
