package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * How soon a large folder is seen and how fast its thumbnails are made, against an OpenSSH of a container behind a slow
 * network. It only measures: LIGHTFORGE_BENCH_PORT has the port. Its /fotos has "slow" (35,000 files, whose `ls` takes
 * 12 s), "jpg" (3,000 of 60 KB) and "png" (300 of 4 MB). Opening a photo is a wait here, as long as [decodeMillis].
 */
class RemoteSpeedTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val port = System.getenv("LIGHTFORGE_BENCH_PORT")?.toIntOrNull()
    private val lines = CopyOnWriteArrayList<Line>()

    @After
    fun stop() {
        scope.cancel()
        lines.forEach(Line::close)
    }

    /** Everything arrives [delayMillis] later, and all together at most at [bytesPerSecond]. */
    private inner class Line(private val delayMillis: Long, private val bytesPerSecond: Long) : Closeable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val open = CopyOnWriteArrayList<Socket>()
        private var free = 0L
        val here = server.localPort

        init {
            lines += this
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val near = server.accept().apply { tcpNoDelay = true }
                        val far = Socket("127.0.0.1", port!!).apply { tcpNoDelay = true }
                        open += near
                        open += far
                        copy(near, far, shared = false)
                        copy(far, near, shared = true)
                    }
                }
            }
        }

        @Synchronized
        private fun arrival(bytes: Int): Long {
            free = maxOf(free, System.nanoTime()) + bytes * 1_000_000_000L / bytesPerSecond
            return free + delayMillis * 1_000_000
        }

        private fun copy(from: Socket, to: Socket, shared: Boolean) {
            val queue = LinkedBlockingQueue<Pair<Long, ByteArray>>(512)
            thread(isDaemon = true) {
                runCatching {
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = from.getInputStream().read(buffer)
                        if (read < 0) break
                        queue.put((if (shared) arrival(read) else System.nanoTime() + delayMillis * 1_000_000) to buffer.copyOf(read))
                    }
                }
                queue.put(0L to ByteArray(0))
            }
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val (at, bytes) = queue.take()
                        if (bytes.isEmpty()) break
                        while (true) {
                            val left = at - System.nanoTime()
                            if (left <= 0) break
                            LockSupport.parkNanos(left)
                        }
                        to.getOutputStream().write(bytes)
                    }
                }
                from.close()
                to.close()
            }
        }

        override fun close() {
            server.close()
            open.forEach { runCatching { it.close() } }
        }
    }

    private inner class App(line: Line, private val decodeMillis: Long, workers: Int?) {
        private val factory = OwnStorageBrowserFactory()
        private fun password() = RemoteCredentials.Password("prueba".toCharArray())
        private fun profile(key: String?) =
            RemoteProfile(name = "s", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = lineHere, username = "ana", root = "/fotos", trustedHostKey = key)
        private val lineHere = line.here
        private val key = try {
            factory.connect(profile(null), password(), RemoteCancellation())
            null
        } catch (error: RemoteStorageException) { error.observedHostKey }
        // Counted, as in the app.
        val sessions = RemoteSessions(traffic = RemoteTrafficBook(null, { RemoteNetworkKind.Wifi })) { _, cancellation -> factory.connect(profile(key), password(), cancellation) }
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()))
        private val cache = RemoteCache(4_000_000_000).also { it.keep(RemoteSaved.Originals, folder.newFolder()) }
        private val store = RemoteThumbnailStore(folder.newFolder(), cache)
        private val decodes = RemoteDecodes(4)
        val decoding = AtomicInteger()
        val made = AtomicInteger()
        private val maker =
            object : RemoteThumbnailMaker {
                override fun fromFile(file: File, ref: RemoteMediaRef, turn: RemoteTurn) = error("not here")

                override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? {
                    if (ref.mimeType == "image/jpeg") read(browser, ref, 128 * 1024)
                    return null
                }

                override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                    read(browser, ref, Long.MAX_VALUE)
                    decodes.run(turn) {
                        decoding.incrementAndGet()
                        Thread.sleep(decodeMillis)
                        decoding.decrementAndGet()
                    }
                    made.incrementAndGet()
                    return RemoteThumbnail(ByteArray(10), full = true)
                }

                private fun read(browser: RemoteBrowser, ref: RemoteMediaRef, most: Long) =
                    browser.open(ref.path).use { file ->
                        val buffer = ByteArray(256 * 1024)
                        var at = 0L
                        while (at < minOf(file.size, most)) at += file.read(at, buffer, 0, minOf(buffer.size.toLong(), most - at).toInt())
                    }
            }
        val thumbnails = RemoteThumbnails(sessions, store, maker)
        val ahead =
            if (workers == null) RemoteLoadAhead(scope, Dispatchers.IO, folders, thumbnails, { true }, cache = cache)
            else RemoteLoadAhead(scope, Dispatchers.IO, folders, thumbnails, { true }, workers = workers, cache = cache)

        fun has(ref: RemoteMediaRef) = store.has(ref)

        init { cache.measure() }
    }

    private fun millis(from: Long) = (System.nanoTime() - from) / 1_000_000

    @Test
    fun aLargeFolder() {
        assumeTrue(port != null)
        val app = App(Line(15, 5_000_000), 30, null)
        val path = RemotePath.parse("/fotos/slow")
        // As when the app is already in the album.
        app.folders.load("s", RemotePath.parse("/fotos"))
        val from = System.nanoTime()
        var tile = 0L
        var picture: Thread? = null
        val seen = java.util.concurrent.atomic.AtomicLong()
        app.folders.read("s", path, RemoteMediaSort.Newest) { read ->
            println("SPEED   ${millis(from)} ms: ${read.state} ${read.content.media.size} inOrder ${read.inOrder}")
            if (tile == 0L && read.content.media.isNotEmpty()) {
                tile = millis(from)
                val first = read.content.media.take(12)
                picture = thread {
                    app.thumbnails.obtain(first[0], needFull = true, RemoteThumbnailEffort(true, true))
                    seen.set(millis(from))
                }
            }
        }
        val all = millis(from)
        picture!!.join()
        println("SPEED large folder: first tile $tile ms, first picture ${seen.get()} ms, everything $all ms")
    }

    @Test
    fun atRest() {
        assumeTrue(port != null)
        for ((name, decode) in listOf("jpg" to 30L, "png" to 250L)) for ((delay, speed) in listOf(5L to 25_000_000L, 25L to 5_000_000L)) for (workers in listOf(2, 4, 6, 8, 12, 16)) {
            val app = App(Line(delay, speed), decode, workers)
            app.folders.load("s", RemotePath.parse("/fotos/$name"))
            app.ahead.enter("s", RemotePath.parse("/fotos/$name"), levels = 1)
            Thread.sleep(2_000)
            val before = app.made.get()
            val from = System.nanoTime()
            var busy = 0
            repeat(100) {
                Thread.sleep(80)
                busy += app.decoding.get()
            }
            val rate = (app.made.get() - before) * 1000.0 / millis(from)
            // What the person waits for one that appears meanwhile.
            val late = app.folders.saved("s", RemotePath.parse("/fotos/$name"))!!.media.let { it.subList(it.size / 3, it.size / 3 + 5) }
            val waits = late.map { val at = System.nanoTime(); app.thumbnails.obtain(it, needFull = true, RemoteThumbnailEffort(true, true)); millis(at) }
            println("SPEED %s, %d ms and %d MB/s, %d workers: %.1f a second, %.1f of 4 decoding, one on screen %s ms".format(name, delay * 2, speed / 1_000_000, workers, rate, busy / 100.0, waits.sorted()[2]))
            app.ahead.stop()
            app.sessions.close()
        }
    }
}
