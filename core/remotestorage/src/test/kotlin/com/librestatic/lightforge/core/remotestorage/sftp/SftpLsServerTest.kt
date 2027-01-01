package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Against real servers: LIGHTFORGE_LS_PORTS has their ports on this computer. Each one has the accounts ana, with a
 * shell; solo, only for files; and cerrada, without a shell; and the folders /fotos/n1000 (n35000, n100000, n150000),
 * raros, inj and prohibida.
 */
class SftpLsServerTest {
    private val ports = System.getenv("LIGHTFORGE_LS_PORTS").orEmpty().split(',').filter { it.isNotBlank() }.map(String::toInt)

    /** Counts what goes through. */
    private class Counter(private val port: Int) : Closeable {
        val bytes = AtomicLong()
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val here = server.localPort

        init {
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val near = server.accept()
                        val far = Socket("127.0.0.1", port)
                        copy(near.getInputStream(), far.getOutputStream(), near, far)
                        copy(far.getInputStream(), near.getOutputStream(), near, far)
                    }
                }
            }
        }

        private fun copy(from: InputStream, to: OutputStream, vararg both: Socket) =
            thread(isDaemon = true) {
                runCatching {
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = from.read(buffer)
                        if (read < 0) break
                        bytes.addAndGet(read.toLong())
                        to.write(buffer, 0, read)
                    }
                }
                both.forEach { runCatching { it.close() } }
            }

        override fun close() = server.close()
    }

    private fun connect(port: Int, user: String = "ana"): RemoteBrowser {
        fun open(key: String?) =
            OwnStorageBrowserFactory().connect(
                RemoteProfile(
                    name = "NAS", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = port, username = user, root = "/", trustedHostKey = key,
                ),
                RemoteCredentials.Password("clave".toCharArray()), RemoteCancellation(),
            )
        return open(assertThrows(RemoteStorageException::class.java) { open(null) }.observedHostKey!!)
    }

    private fun RemoteBrowser.bySftp(folder: RemotePath): RemoteListing = (this as SftpRemoteBrowser).ask(folder, RemoteBrowser.MaxRows, null)

    private fun List<RemoteItem>.sorted() = sortedBy { it.name }

    @Test
    fun bothWaysSayTheSame() {
        assumeTrue(ports.isNotEmpty())
        for (port in ports) connect(port).use { browser ->
            assertEquals(RemoteOrder.By.entries.toSet(), browser.orders())
            val folders = mutableListOf(RemotePath.parse("/fotos/n1000"), RemotePath.parse("/fotos/raros"), RemotePath.parse("/fotos/salto"), RemotePath.parse("/fotos/inj"))
            folders += browser.bySftp(folders.last()).items.filter { it.directory }.map { folders.last().child(it.name) }
            for (folder in folders) {
                for (by in RemoteOrder.By.entries) assertEquals("$port $folder $by", browser.bySftp(folder).items.sorted(), browser.read(folder, RemoteOrder(by)).items.sorted())
                val print = browser.read(folder).fingerprint
                if (print != null) assertEquals("$folder", print, browser.fingerprint(folder, print.kind))
            }
            assertTrue("$port", folders.size > 8)
            val refused = assertThrows(RemoteStorageException::class.java) { browser.read(RemotePath.parse("/fotos/prohibida")) }
            assertEquals(RemoteFailure.PERMISSION, refused.failure)
            assertEquals("nothing ran", emptyList<String>(), listOf("/", "/tmp", "/home/ana", "/fotos/inj").flatMap { browser.bySftp(RemotePath.parse(it)).items.map { item -> item.name } }.filter { it == "PWN" || "pwned" in it && ';' !in it })
        }
    }

    @Test
    fun accountsWithoutAShellAreListedAsAlways() {
        assumeTrue(ports.isNotEmpty())
        for (port in ports) connect(port, "solo").use { browser ->
            val listing = browser.read(RemotePath.parse("/fotos/n1000"), RemoteOrder(RemoteOrder.By.Name))
            assertEquals(1000, listing.items.size)
            assertNull(listing.order)
            assertEquals(emptySet<RemoteOrder.By>(), browser.orders())
            assertTrue("the connection is still good", browser.connected)
        }
        // Without a shell this server does not even start SFTP, as before.
    }

    @Test
    fun howLongItTakes() {
        assumeTrue(ports.isNotEmpty() && System.getenv("LIGHTFORGE_LS_MEASURE") != null)
        // What is left is what a phone gives to the app.
        val runtime = Runtime.getRuntime()
        val ballast = ArrayList<ByteArray>()
        while (runtime.maxMemory() - ballast.size * MB / 4 > 193 * MB) ballast += ByteArray(MB.toInt() / 4 - 16)
        fun used(): Long { repeat(3) { System.gc(); Thread.sleep(50) }; return runtime.totalMemory() - runtime.freeMemory() }
        for (port in ports) Counter(port).use { counter ->
            fun measure(what: String, warm: Boolean = true, work: (RemoteBrowser) -> Any?) {
                connect(counter.here).use { browser ->
                    if (warm) browser.orders()
                    val empty = used()
                    val sent = counter.bytes.get()
                    val start = System.nanoTime()
                    val result = work(browser)
                    val millis = (System.nanoTime() - start) / 1_000_000
                    println("MEDIDA $port $what ms=$millis KB=${(counter.bytes.get() - sent) / 1024} heapKB=${(used() - empty) / 1024} ${if (result is RemoteListing) result.items.size else result != null}")
                }
            }
            measure("probe", warm = false) { it.orders() }
            for (count in listOf(1_000, 35_000, 100_000, 150_000)) {
                val folder = RemotePath.parse("/fotos/n$count")
                measure("$count sftp") { it.bySftp(folder) }
                var kind = ""
                measure("$count ls") { it.read(folder, RemoteOrder(RemoteOrder.By.Modified)).also { listing -> assertNotNull(listing.order); kind = listing.fingerprint!!.kind } }
                measure("$count first") { browser ->
                    val start = System.nanoTime()
                    var first = 0L
                    browser.read(folder, RemoteOrder(RemoteOrder.By.Modified)) { if (first == 0L) first = (System.nanoTime() - start) / 1_000_000 }
                    println("MEDIDA $port $count firstPart ms=$first")
                    null
                }
                measure("$count refresh10-date") { browser -> repeat(10) { browser.folderTime(folder)!! } }
                measure("$count refresh10-hash") { browser -> repeat(10) { browser.fingerprint(folder, kind)!! } }
            }
        }
        assertTrue(ballast.isNotEmpty())
    }

    private companion object {
        const val MB = 1024 * 1024L
    }
}
