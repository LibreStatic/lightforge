package com.librestatic.lightforge.core.remotestorage.webdav

import com.librestatic.lightforge.core.remotestorage.CountedRequests
import com.librestatic.lightforge.core.remotestorage.CountedSockets
import com.librestatic.lightforge.core.remotestorage.PinnedTls
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.Pipe
import okio.buffer

/** The handful of WebDAV requests the app needs, over one HTTP client. Never follows redirects. */
internal class WebDavClient(
    private val profile: RemoteProfile,
    credentials: RemoteCredentials,
    private val cancellation: RemoteCancellation,
    timeoutMillis: Long = 30_000,
) : Closeable {
    private val trusted = profile.trustedHostKey
    private val tls = PinnedTls(trusted)
    private val authorization: String
    private val http: OkHttpClient
    private val canceller = Closeable { http.dispatcher.cancelAll() }

    @Volatile var closed = false
        private set

    /** The confirmed certificate, or a plain note that there is none. */
    val identity: String
        get() = tls.observed ?: "HTTP"

    init {
        profile.validate()
        require(profile.protocol == RemoteProtocol.WEBDAV)
        val password = credentials as? RemoteCredentials.Password
            ?: throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
        // OkHttp only takes text, so this copy lives as long as the connection.
        authorization = Credentials.basic(profile.username, String(password.value), Charsets.UTF_8)
        http = OkHttpClient.Builder()
            .connectTimeout(15_000, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .sslSocketFactory(tls.context().socketFactory, tls.trustManager)
            .hostnameVerifier(tls.hostnameVerifier)
            .dns(
                object : Dns {
                    override fun lookup(hostname: String) =
                        Dns.SYSTEM.lookup(if (hostname == UnprotectedServer) profile.host else hostname)
                }
            )
            .apply {
                val traffic = cancellation.traffic ?: return@apply
                if (!profile.tls) socketFactory(CountedSockets(traffic))
                else CountedRequests(traffic).let { addNetworkInterceptor(it).eventListener(it.greetings) }
            }
            .build()
        cancellation.register(canceller)
    }

    private fun url(path: RemotePath, directory: Boolean): HttpUrl =
        HttpUrl.Builder()
            .scheme(if (profile.tls) "https" else "http")
            .host(profile.host)
            .port(profile.port)
            .apply {
                path.segments.forEach(::addPathSegment)
                if (directory && path.segments.isNotEmpty()) addPathSegment("")
            }
            .build()

    private fun request(path: RemotePath, directory: Boolean = false): Request.Builder {
        val address = url(path, directory)
        // Without it the server answers 401 once its certificate was accepted, and no sign-in is tried.
        val request = Request.Builder().apply { if (!cancellation.identityOnly) header("Authorization", authorization) }
        if (profile.tls) return request.url(address)
        val host = if (':' in address.host) "[${address.host}]" else address.host
        return request.url(address.newBuilder().host(UnprotectedServer).build())
            .header("Host", if (address.port == 80) host else "$host:${address.port}")
    }

    private fun execute(request: Request): Response {
        cancellation.check()
        if (closed) throw RemoteStorageException(RemoteFailure.CONNECTION)
        return try {
            http.newCall(request).execute()
        } catch (error: Exception) {
            throw translate(error)
        }
    }

    private fun translate(error: Exception): RemoteStorageException {
        cancellation.check()
        return when (error) {
            is RemoteStorageException -> error
            is IllegalArgumentException -> RemoteStorageException(RemoteFailure.INVALID_PATH)
            else -> tls.failure() ?: when {
                error !is javax.net.ssl.SSLException || tls.observed != null -> RemoteStorageException(RemoteFailure.CONNECTION)
                // Something answered at that address but it never showed a certificate: not a missing server. One that
                // was confirmed with a certificate had protection, so nobody is told to go on without it.
                trusted != null -> RemoteStorageException(RemoteFailure.UNSUPPORTED)
                else -> RemoteStorageException(RemoteFailure.UNSUPPORTED, refusal = RemoteRefusal.UNPROTECTED_ONLY)
            }
        }
    }

    private fun Response.requireSuccess(): Response {
        if (isSuccessful) return this
        val status = code
        close()
        throw RemoteStorageException(davFailure(status))
    }

    private fun propfind(path: RemotePath, directory: Boolean, depth: Int): List<WebDavEntry> =
        mutableListOf<WebDavEntry>().also { propfind(path, directory, depth, it::add) }

    private fun propfind(path: RemotePath, directory: Boolean, depth: Int, onEntry: (WebDavEntry) -> Unit) {
        val request = request(path, directory)
            .method("PROPFIND", PropfindBody.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", depth.toString())
            .build()
        execute(request).requireSuccess().use { response ->
            // Anything but a multistatus answer is a web page or a server that does not speak WebDAV.
            if (response.code != 207) throw RemoteStorageException(RemoteFailure.UNSUPPORTED)
            try {
                WebDavXml.parse(response.body!!.byteStream(), onEntry)
            } catch (error: Exception) {
                throw translate(error)
            }
        }
    }

    fun list(folder: RemotePath, limit: Int, onPart: ((RemoteRows) -> Unit)? = null): RemoteListing {
        val rows = RemoteRows.Builder()
        var truncated = false
        propfind(folder, directory = true, depth = 1) {
            // A server may answer with the folder itself first, last or not at all.
            if (it.path.segments.size != folder.segments.size + 1 || it.path.parent != folder) return@propfind
            if (rows.size == limit) truncated = true
            else {
                rows.add(it.item)
                if (RemoteBrowser.isPart(rows.size)) onPart?.invoke(rows.rows())
            }
        }
        return RemoteListing(rows.rows(), truncated)
    }

    /** By the date of the folder, which most servers take from the disk. Without one there is nothing to go by. */
    fun folderTime(folder: RemotePath): Long? =
        propfind(folder, directory = true, depth = 0).firstOrNull()?.item?.modifiedMillis?.takeIf { it > 0 }

    fun stat(path: RemotePath): RemoteItem? =
        try {
            propfind(path, directory = false, depth = 0).firstOrNull()?.item?.copy(name = path.name)
        } catch (error: RemoteStorageException) {
            when (error.failure) {
                RemoteFailure.NOT_FOUND -> null
                // Some servers send a folder asked for without its final slash to the right address.
                RemoteFailure.INVALID_PATH -> propfind(path, directory = true, depth = 0).firstOrNull()?.item?.copy(name = path.name)
                else -> throw error
            }
        }

    /** The file from [offset], up to [length] bytes when given. */
    fun read(path: RemotePath, offset: Long, length: Long? = null): InputStream {
        val builder = request(path).get()
        // Compressed answers would make the positions meaningless.
        builder.header("Accept-Encoding", "identity")
        if (offset > 0 || length != null) {
            builder.header("Range", "bytes=$offset-" + (length?.let { offset + it - 1 } ?: ""))
        }
        val response = execute(builder.build()).requireSuccess()
        val source = response.body!!.byteStream()
        val stream = object : InputStream() {
            override fun read(): Int = guarded { source.read() }

            override fun read(bytes: ByteArray, start: Int, count: Int): Int = guarded { source.read(bytes, start, count) }

            override fun close() = response.close()

            private inline fun guarded(block: () -> Int): Int =
                try {
                    block()
                } catch (error: IOException) {
                    throw translate(error)
                }
        }
        if (response.code != 206 && offset > 0) {
            // The server ignored the range and is sending everything from the start.
            try {
                skipFully(stream, offset)
            } catch (error: Exception) {
                stream.close()
                throw error
            }
        }
        return stream
    }

    private fun skipFully(input: InputStream, count: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = count
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) throw RemoteStorageException(RemoteFailure.CONNECTION)
            left -= read
        }
    }

    /** Uploads to a name that must be free. Closing the stream waits for the server's answer. */
    fun create(path: RemotePath): OutputStream {
        cancellation.check()
        val pipe = Pipe(1L shl 20)
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()

            override fun isOneShot() = true

            override fun writeTo(sink: BufferedSink) {
                pipe.source.use { sink.writeAll(it) }
            }
        }
        val call = http.newCall(request(path).put(body).header("If-None-Match", "*").build())
        val answered = CountDownLatch(1)
        var failure: RemoteStorageException? = null
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) =
                    finish { throw translate(e) }

                override fun onResponse(call: Call, response: Response) =
                    finish { response.requireSuccess().close() }

                private fun finish(block: () -> Unit) {
                    try {
                        block()
                    } catch (error: RemoteStorageException) {
                        failure = error
                    } finally {
                        // Unblocks a writer the server stopped listening to.
                        pipe.cancel()
                        answered.countDown()
                    }
                }
            },
        )
        val sink = pipe.sink.buffer()
        return object : OutputStream() {
            private var ended = false

            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

            override fun write(bytes: ByteArray, start: Int, length: Int) {
                try {
                    sink.write(bytes, start, length)
                } catch (error: IOException) {
                    answered.await()
                    throw failure ?: translate(error)
                }
            }

            override fun close() {
                if (ended) return
                ended = true
                val unsent = runCatching { sink.close() }.exceptionOrNull()
                answered.await()
                failure?.let { throw it }
                if (unsent != null) throw RemoteStorageException(RemoteFailure.CONNECTION)
            }
        }
    }

    fun createFolder(path: RemotePath) {
        try {
            execute(request(path, directory = true).method("MKCOL", null).build()).requireSuccess().close()
        } catch (error: RemoteStorageException) {
            // The standard answer for a name that is taken is 405.
            if (error.failure == RemoteFailure.UNSUPPORTED && stat(path) != null)
                throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
            throw error
        }
    }

    fun move(from: RemotePath, to: RemotePath, directory: Boolean) {
        execute(
            request(from, directory)
                .method("MOVE", null)
                .header("Destination", url(to, directory).toString())
                .header("Overwrite", "F")
                .build(),
        ).requireSuccess().close()
    }

    fun delete(path: RemotePath, directory: Boolean) {
        execute(request(path, directory).delete().build()).requireSuccess().close()
    }

    override fun close() {
        if (closed) return
        closed = true
        http.dispatcher.cancelAll()
        cancellation.unregister(canceller)
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
        // Under TLS nobody else says that it ended.
        cancellation.traffic?.done()
    }

    private companion object {
        /**
         * Android lets the app speak without TLS only to this made-up name, so the exception covers the server the
         * person chose and nothing else. See network_security_config.xml.
         */
        const val UnprotectedServer = "own-server.invalid"
        const val PropfindBody =
            """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:ishidden/></d:prop></d:propfind>"""
    }
}

internal fun davFailure(status: Int): RemoteFailure =
    when (status) {
        401 -> RemoteFailure.AUTHENTICATION
        403 -> RemoteFailure.PERMISSION
        507 -> RemoteFailure.NO_SPACE
        404, 409, 410 -> RemoteFailure.NOT_FOUND
        412 -> RemoteFailure.ALREADY_EXISTS
        423 -> RemoteFailure.CONFLICT
        405, 415, 501 -> RemoteFailure.UNSUPPORTED
        in 300..399 -> RemoteFailure.INVALID_PATH
        else -> RemoteFailure.CONNECTION
    }
