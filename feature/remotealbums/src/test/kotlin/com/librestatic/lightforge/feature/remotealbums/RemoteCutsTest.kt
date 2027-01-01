package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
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
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What a connection that fails does to the thumbnails of a folder and to the folder that is on screen meanwhile, against
 * an OpenSSH of a container: LIGHTFORGE_CUT_PORTS has the port of a usual one and of one that takes a single channel and
 * a single new connection at a time.
 */
class RemoteCutsTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ports = System.getenv("LIGHTFORGE_CUT_PORTS").orEmpty().split(',').filter { it.isNotBlank() }.map(String::toInt)
    private val lines = CopyOnWriteArrayList<Line>()

    @After
    fun stop() {
        scope.cancel()
        lines.forEach(Line::close)
    }

    /** The network between both. */
    private inner class Line(port: Int) : Closeable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val open = CopyOnWriteArrayList<Socket>()
        val here = server.localPort
        /** Nothing arrives, and nobody is told. */
        @Volatile var silent = false
        /** Nobody gets in. */
        @Volatile var down = false
        @Volatile var bytesPerSecond = Long.MAX_VALUE
        @Volatile var connections = 0

        init {
            lines += this
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val near = server.accept()
                        if (down) {
                            near.close()
                            continue
                        }
                        connections++
                        val far = Socket("127.0.0.1", port)
                        open += near
                        open += far
                        copy(near, far)
                        copy(far, near)
                    }
                }
            }
        }

        private fun copy(from: Socket, to: Socket) =
            thread(isDaemon = true) {
                runCatching {
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = from.getInputStream().read(buffer)
                        if (read < 0) break
                        while (silent) Thread.sleep(5)
                        if (bytesPerSecond != Long.MAX_VALUE) Thread.sleep(read * 1000 / bytesPerSecond)
                        to.getOutputStream().write(buffer, 0, read)
                    }
                }
                from.close()
                to.close()
            }

        fun cut() {
            open.forEach { runCatching { it.setSoLinger(true, 0); it.close() } }
            open.clear()
        }

        override fun close() {
            server.close()
            cut()
        }
    }

    private class Result(val status: RemoteLoadAheadState?, val made: Int, val refused: List<RemoteFailure>, val connections: Int)

    private fun run(port: Int, millis: Long, idleMillis: Long = 60_000, decode: Long = 20, trouble: suspend Line.() -> Unit): Result {
        val line = Line(port)
        val factory = OwnStorageBrowserFactory()
        fun profile(key: String?) =
            RemoteProfile(name = "s", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = line.here, username = "ana", root = "/fotos", trustedHostKey = key)
        fun password() = RemoteCredentials.Password("prueba".toCharArray())
        val key = try {
            factory.connect(profile(null), password(), com.librestatic.lightforge.core.remotestorage.RemoteCancellation())
            null
        } catch (error: RemoteStorageException) { error.observedHostKey }
        val sessions = RemoteSessions(idleMillis = idleMillis, log = { println("CUT   $it") }) { _, cancellation -> factory.connect(profile(key), password(), cancellation) }
        val folders = RemoteFolders(sessions, RemoteFolderCache(folder.newFolder()))
        val cache = RemoteCache(1_000_000_000)
        val store = RemoteThumbnailStore(folder.newFolder(), cache)
        val made = CopyOnWriteArrayList<String>()
        val maker =
            object : RemoteThumbnailMaker {
                override fun fromFile(file: File, ref: RemoteMediaRef, turn: RemoteTurn) = error("not here")
                override fun embedded(browser: RemoteBrowser, ref: RemoteMediaRef): RemoteThumbnail? = null
                override fun full(browser: RemoteBrowser, ref: RemoteMediaRef, turn: RemoteTurn): RemoteThumbnail {
                    browser.open(ref.path).use { file ->
                        val buffer = ByteArray(128 * 1024)
                        var at = 0L
                        while (true) {
                            val read = file.read(at, buffer, 0, buffer.size)
                            if (read <= 0) break
                            at += read
                            Thread.sleep(decode)
                        }
                    }
                    made += ref.name
                    return RemoteThumbnail(ByteArray(10), full = true)
                }
            }
        val ahead = RemoteLoadAhead(scope, Dispatchers.IO, folders, RemoteThumbnails(sessions, store, maker), { true }, cache = cache)
        val refused = CopyOnWriteArrayList<RemoteFailure>()
        val path = RemotePath.parse("/fotos/a")
        runBlocking {
            folders.load("s", path)
            ahead.enter("s", path, levels = 1)
            // The folder that is on screen is looked at again by itself.
            val screen = look(folders, path, refused)
            delay(300)
            line.trouble()
            val end = System.currentTimeMillis() + millis
            while (System.currentTimeMillis() < end && ahead.state.value?.status == RemoteLoadAheadState.Status.Running) delay(50)
            screen.cancelAndJoin()
        }
        return Result(ahead.state.value, made.size, refused, line.connections).also { sessions.close() }
    }

    private fun look(folders: RemoteFolders, path: RemotePath, refused: MutableList<RemoteFailure>) =
        scope.launch {
            while (true) {
                try {
                    folders.read("s", path, RemoteMediaSort.Newest)
                } catch (error: RemoteStorageException) {
                    refused += error.failure
                }
                delay(200)
            }
        }

    @Test
    fun nothingIsSaidAndNothingIsMissing() {
        assumeTrue(ports.size == 2)
        fun tell(name: String, result: Result, whole: Boolean = true) {
            println("CUT $name: preload ${result.status?.status} ${result.status?.done}/${result.status?.total} made ${result.made}; folder refused ${result.refused.size} ${result.refused.toSet()}; connections ${result.connections}")
            assertEquals(name, emptyList<RemoteFailure>(), result.refused)
            if (whole) assertEquals(name, 60 to RemoteLoadAheadState.Status.Done, result.made to result.status?.status)
        }
        tell("nothing wrong", run(ports[0], 60_000) {})
        tell("ten cuts", run(ports[0], 60_000) { repeat(10) { cut(); delay(500) } })
        tell("cut, 2 s without network", run(ports[0], 60_000) { down = true; cut(); delay(2_000); down = false })
        tell("slow phone", run(ports[0], 40_000, decode = 1_500) {}, whole = false)
        tell("slow network", run(ports[0], 60_000) { bytesPerSecond = 300_000 }, whole = false)
        tell("silent 35 s", run(ports[0], 60_000) { silent = true; delay(35_000); silent = false })
        tell("one channel, one new connection", run(ports[1], 60_000) {})
        tell("one channel, ten cuts", run(ports[1], 60_000) { repeat(10) { cut(); delay(500) } })
    }
}
