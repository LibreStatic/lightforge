package com.librestatic.lightforge.core.remotestorage.ftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.listFollowingLinks
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Test

/** The test server of the other classes hides links, so this one repeats what vsftpd and Pure-FTPd answer. */
private class LinksServer(
    private val abilities: List<String> = emptyList(),
    /** What LIST or MLSD answers for a folder and an argument; null refuses it. */
    private val listing: ((folder: String, argument: String) -> List<String>?)? = null,
) : Closeable {
    private val control = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val data = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    val port = control.localPort
    /** Every path that a command named. */
    val asked: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    private val features = listOf("211-Features", " UTF8", " SIZE") + abilities + "211 End"
    private val top =
        listOf(
            "drwxr-xr-x    1 0        0               0 Dec 30 05:31 real",
            "-rw-r--r--    1 0        0               2 Dec 30 05:31 f.txt",
            "lrwxrwxrwx    1 0        0               4 Dec 30 05:31 d_link -> real",
            "lrwxrwxrwx    1 0        0               5 Dec 30 05:31 f_link -> f.txt",
            "lrwxrwxrwx    1 0        0               4 Dec 30 05:31 roto -> nada",
        )

    init {
        thread(isDaemon = true) { runCatching { answer() } }
    }

    private fun answer() = control.accept().use { socket ->
        val output = socket.getOutputStream()
        fun say(vararg lines: String) = output.run { write(lines.joinToString("\r\n", postfix = "\r\n").toByteArray()); flush() }
        var folder = "/"
        say("220 Hello")
        for (line in socket.getInputStream().bufferedReader().lineSequence()) {
            val argument = line.substringAfter(' ', "")
            if (argument.startsWith("/")) asked += argument
            when (line.substringBefore(' ').uppercase()) {
                "USER" -> say("331 Password")
                "PASS" -> say("230 In")
                "SYST" -> say("215 UNIX Type: L8")
                "FEAT" -> say(*features.toTypedArray())
                "CWD" -> {
                    val there = argument in setOf("/", "/real", "/d_link")
                    if (there) folder = argument
                    say(if (there) "250 Done" else "550 No")
                }
                "SIZE" -> say(if (argument in setOf("/f.txt", "/f_link")) "213 2" else "550 No")
                "EPSV" -> say("229 Entering (|||" + data.localPort + "|)")
                "PASV" -> say("227 Entering (127,0,0,1," + data.localPort / 256 + "," + data.localPort % 256 + ")")
                "LIST", "MLSD" -> {
                    val lines = if (listing == null) top.takeIf { folder == "/" }.orEmpty() else listing.invoke(folder, argument)
                    asked += line
                    say("150 Here")
                    data.accept().use { files ->
                        if (!lines.isNullOrEmpty()) files.getOutputStream().write(lines.joinToString("\r\n", postfix = "\r\n").toByteArray())
                    }
                    say(if (lines == null) "550 No" else "226 Done")
                }
                else -> say("200 Fine")
            }
        }
    }

    override fun close() {
        control.close()
        data.close()
    }
}

class FtpLinksTest {
    @Test(timeout = 60_000)
    fun aLinkIsListedWithoutAskingWhereItLeads() {
        LinksServer().use { server ->
            OwnStorageBrowserFactory().connect(
                RemoteProfile(
                    name = "NAS", protocol = RemoteProtocol.FTP, host = "127.0.0.1", port = server.port,
                    username = "ana", root = "/", tls = false,
                ),
                RemoteCredentials.Password("clave".toCharArray()),
                RemoteCancellation(),
            ).use { browser ->
                // Name, whether it is a folder, its size, and where it says that it leads.
                assertEquals(
                    setOf(
                        listOf("real", true, 0L, false, null),
                        listOf("f.txt", false, 2L, false, null),
                        listOf("d_link", false, 0L, true, "real"),
                        listOf("f_link", false, 0L, true, "f.txt"),
                        listOf("roto", false, 0L, true, "nada"),
                    ),
                    browser.list(RemotePath.Root).items.map { listOf(it.name, it.directory, it.size, it.link, it.target) }.toSet(),
                )
                assertEquals(setOf("/"), server.asked.filterNot { it.startsWith("LIST") }.toSet())

                // For the folder of the backups, where the person set no limit, as before.
                assertEquals(
                    setOf(listOf("real", true, 0L), listOf("f.txt", false, 2L), listOf("d_link", true, 0L), listOf("f_link", false, 2L)),
                    browser.listFollowingLinks(RemotePath.Root).items.map { listOf(it.name, it.directory, it.size) }.toSet(),
                )
                assertEquals(0, browser.list(RemotePath.parse("/d_link")).items.size)
            }
        }
    }

    private fun folder(name: String) = "drwxr-xr-x    1 0        0               0 Dec 30 05:31 $name"

    private fun names(server: LinksServer, vararg paths: String): List<List<String>> =
        OwnStorageBrowserFactory().connect(
            RemoteProfile(
                name = "NAS", protocol = RemoteProtocol.FTP, host = "127.0.0.1", port = server.port,
                username = "ana", root = "/", tls = false,
            ),
            RemoteCredentials.Password("clave".toCharArray()),
            RemoteCancellation(),
        ).use { browser -> paths.map { path -> browser.list(RemotePath.parse(path)).items.map { it.name } } }

    /** vsftpd only names them when asked, and then adds the folder itself and the one above it. */
    @Test(timeout = 60_000)
    fun asksForTheHiddenNames() {
        val all = listOf(folder("."), folder(".."), folder(".privadas"), folder("viaje"))
        LinksServer { _, argument -> if (argument == "-a") all else all.drop(3) }.use { server ->
            assertEquals(listOf(listOf(".privadas", "viaje")), names(server, "/"))
            assertEquals(listOf("LIST -a"), server.asked.filter { it.startsWith("LIST") })
        }
    }

    @Test(timeout = 60_000)
    fun aServerThatDoesNotUnderstandThatIsAskedAsBefore() {
        for (answer in listOf<List<String>?>(emptyList(), null)) {
            LinksServer { _, argument -> if (argument.isEmpty()) listOf(folder("viaje")) else answer }.use { server ->
                assertEquals(listOf(listOf("viaje"), listOf("viaje")), names(server, "/", "/real"))
                assertEquals(listOf("LIST -a", "LIST", "LIST"), server.asked.filter { it.startsWith("LIST") }.map { it.trim() })
            }
        }
    }

    /** The standard lets them come with their real names: the folder would be inside itself without end. */
    @Test(timeout = 60_000)
    fun theFolderItselfIsNotInsideIt() {
        val lines =
            listOf(
                "type=cdir;modify=20261230053100; real", "Modify=20261230053100;Type=pdir; /", "type=pdir;modify=20261230053100; ..",
                "type=dir;modify=20261230053100; .privadas", "type=dir;modify=20261230053100; type=cdir; x",
            )
        LinksServer(listOf(" MLST type*;size*;modify*;")) { _, _ -> lines }.use { server ->
            assertEquals(listOf(listOf(".privadas", "type=cdir; x")), names(server, "/real"))
        }
    }
}
