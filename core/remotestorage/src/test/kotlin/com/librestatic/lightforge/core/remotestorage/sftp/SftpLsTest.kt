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
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder.By
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.concurrent.CopyOnWriteArrayList
import org.apache.sshd.common.file.nativefs.NativeFileSystemFactory
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.command.CommandFactory
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Listing with `ls`: a server whose commands really run in the shell of this computer, and rows of other systems. */
class SftpLsTest {
    @get:Rule val folder = TemporaryFolder()
    private val commands = CopyOnWriteArrayList<String>()
    private var server: SshServer? = null
    private val files by lazy { folder.newFolder("fotos").canonicalFile }

    /** Runs it as an SSH server would. */
    private inner class Shell(private val run: (String) -> List<String>) : CommandFactory {
        override fun createCommand(channel: ChannelSession, text: String): Command {
            commands += text
            return object : Command {
                private lateinit var out: OutputStream
                private lateinit var err: OutputStream
                private lateinit var exit: ExitCallback
                private var process: Process? = null

                override fun setInputStream(value: InputStream) = Unit

                override fun setOutputStream(value: OutputStream) = value.let { out = it }

                override fun setErrorStream(value: OutputStream) = value.let { err = it }

                override fun setExitCallback(value: ExitCallback) = value.let { exit = it }

                override fun start(channel: ChannelSession, environment: Environment) {
                    val process = ProcessBuilder(run(text)).directory(files).start().also { process = it }
                    Thread {
                        runCatching {
                            process.inputStream.copyTo(out)
                            out.flush()
                            process.errorStream.copyTo(err)
                            err.flush()
                        }
                        exit.onExit(process.waitFor())
                    }.start()
                }

                override fun destroy(channel: ChannelSession) {
                    process?.destroy()
                }
            }
        }
    }

    private fun sh(text: String) = listOf("sh", "-c", text)

    private fun connect(virtual: Boolean = false, run: ((String) -> List<String>)? = ::sh): RemoteBrowser {
        val started =
            SshServer.setUpDefaultServer().apply {
                host = "127.0.0.1"
                keyPairProvider = SimpleGeneratorHostKeyProvider().apply { algorithm = "RSA" }
                setPasswordAuthenticator { _, password, _ -> password == "clave" }
                subsystemFactories = listOf(SftpSubsystemFactory())
                fileSystemFactory = if (virtual) VirtualFileSystemFactory(files.toPath()) else NativeFileSystemFactory()
                if (run != null) commandFactory = Shell(run)
                start()
            }
        server = started
        fun open(key: String?) =
            OwnStorageBrowserFactory().connect(
                RemoteProfile(
                    name = "NAS", protocol = RemoteProtocol.SFTP, host = "127.0.0.1", port = started.port, username = "ana", root = "/",
                    trustedHostKey = key,
                ),
                RemoteCredentials.Password("clave".toCharArray()), RemoteCancellation(),
            )
        return open(assertThrows(RemoteStorageException::class.java) { open(null) }.observedHostKey!!)
    }

    @After
    fun stop() {
        server?.stop(true)
        server = null
    }

    private fun path(file: File) = RemotePath.parse(file.path)

    private fun file(name: String, size: Int = 1, seconds: Long = 1_600_000_000, parent: File = files) =
        File(parent, name).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(size))
            Files.setLastModifiedTime(toPath(), FileTime.fromMillis(seconds * 1000 + 789))
        }

    private fun onlyHere() = assumeTrue(File("/bin/sh").canExecute() && System.getProperty("os.name") == "Linux")

    private val odd =
        listOf(
            "it's.jpg", "a\"b.jpg", "\$HOME.jpg", "`id`.jpg", "\$(touch PWNED).jpg", "a;touch PWNED;.jpg", "-rf.jpg", "--help.jpg",
            "a -> b.jpg", "ñandú 🐦.jpg", "  dos.jpg", "fin ", "a\\b.jpg", "*.jpg", "&& touch PWNED.jpg", "| touch PWNED", "!!.jpg", "?.jpg",
            "total 5", "-rw-r--r-- 1 0 0 5 2026-01-01 00:00:00 +0000 x.jpg", ".oculto.jpg",
        )

    /** The same server, asked as one that takes no commands. */
    private fun RemoteBrowser.withoutCommand(folder: RemotePath): List<RemoteItem> =
        (this as SftpRemoteBrowser).ask(folder, RemoteBrowser.MaxItems, null).items.sortedBy { it.name }

    @Test
    fun givesTheSameAsSftpForAnyName() {
        onlyHere()
        odd.forEachIndexed { index, name -> file(name, index + 1, 1_600_000_000L + index) }
        File(files, "carpeta").mkdir()
        file("fuera.jpg", parent = folder.root)
        mapOf("lazo" to "../fuera.jpg", "x -> y" to "z -> w.jpg", "roto" to "nada", "a -> b" to "it's").forEach { (name, target) ->
            Files.createSymbolicLink(File(files, name).toPath(), File(target).toPath())
        }
        connect().use { browser ->
            val listing = browser.read(path(files), RemoteOrder(By.Name))
            assertEquals("it was the command that listed it", RemoteOrder(By.Name), listing.order)
            // This server gives no size for folders, and nobody uses it.
            fun List<RemoteItem>.sorted() = map { if (it.directory) it.copy(size = 0) else it }.sortedBy { it.name }
            assertEquals(browser.withoutCommand(path(files)).sorted(), listing.items.sorted())
            assertEquals("z -> w.jpg", listing.items.first { it.name == "x -> y" }.target)
        }
        assertTrue(files.list()!!.none { it == "PWNED" })
    }

    @Test
    fun theNameOfAFolderCannotRunAnything() {
        onlyHere()
        val names =
            listOf(
                "it's; touch PWNED #", "'; touch PWNED; '", "\$(touch PWNED)", "`touch PWNED`", "\"; touch PWNED; \"", "-la", "--help",
                "a -> b", "a\\'; touch PWNED; '", "&& touch PWNED", "| touch PWNED", " ", "*", "~", "\\", "'\"'\"'; touch PWNED; '",
            )
        names.forEachIndexed { index, name -> file("$index.jpg", parent = File(files, name)) }
        connect().use { browser ->
            names.forEachIndexed { index, name ->
                val inside = path(files).child(name)
                assertEquals(name, listOf("$index.jpg"), browser.list(inside).items.map { it.name })
                browser.read(inside).fingerprint?.let { assertEquals(name, it, browser.fingerprint(inside, it.kind)) }
            }
        }
        assertEquals("nothing ran", emptyList<File>(), files.walk().filter { it.name == "PWNED" }.toList())
        val sent = Regex("LC_ALL=C (ls -lnA --full-time( --zero)?( -v| -t| -S)?( -r)?|ls -1A) -- '.*'( \\| sha256sum)?")
        assertEquals("only the commands that were agreed", emptyList<String>(), commands.filterNot(sent::matches))
        assertTrue("never a path that some shells read in another way", commands.none { '\\' in it })
        assertTrue("the others did go through the command", commands.count { files.path in it } >= names.size)
    }

    @Test
    fun aPathCanOnlyBeText() {
        assertEquals("'/a/it'\"'\"'s/'", LsCommand.quoted(RemotePath.parse("/a/it's")))
        assertEquals("'/'", LsCommand.quoted(RemotePath.Root))
        assertNull(LsCommand.quoted(RemotePath(listOf("a\\b"))))
        assertThrows(IllegalArgumentException::class.java) { RemotePath(listOf("a\nb")) }
    }

    @Test
    fun aNameWithALineEndNeverMakesAFileThatIsNotThere() {
        onlyHere()
        file("b.jpg")
        val row = "-rw-r--r-- 1 0 0 5 2026-01-01 00:00:00 +0000 falsa.jpg"
        // A folder of that name keeps the test the same with any file system.
        val made = File(files, "a\n$row")
        assumeTrue(runCatching { made.createNewFile() }.getOrDefault(false))
        // As a GNU from before it could end the rows with a zero, too.
        val old = { text: String -> sh(if ("--zero" in text) "exit 2" else text) }
        for (run in listOf(old, ::sh)) {
            // This server writes the line end as "?" when it is SFTP that lists, which is one name and not two.
            connect(run = run).use {
                assertEquals(listOf("b.jpg"), it.list(path(files)).items.map { item -> item.name }.filterNot { name -> name == "a?$row" })
            }
            stop()
        }
        // The same trick in what a link says.
        made.delete()
        Files.createSymbolicLink(File(files, "l").toPath(), File("x\n$row").toPath())
        connect(run = old).use { assertEquals(setOf("b.jpg", "l"), it.list(path(files)).items.map { item -> item.name }.toSet()) }
    }

    @Test
    fun theServerSorts() {
        onlyHere()
        file("foto10.jpg", 5, 1_600_000_300)
        file("foto2.jpg", 9, 1_600_000_100)
        file("Foto1.jpg", 1, 1_600_000_200)
        connect().use { browser ->
            fun names(by: By, reversed: Boolean = false) =
                browser.read(path(files), RemoteOrder(by, reversed)).also { assertEquals(RemoteOrder(by, reversed), it.order) }.items.map { it.name }
            assertEquals(By.entries.toSet(), browser.orders())
            assertEquals(listOf("Foto1.jpg", "foto2.jpg", "foto10.jpg"), names(By.Name))
            assertEquals(listOf("Foto1.jpg", "foto10.jpg", "foto2.jpg"), names(By.ExactName))
            assertEquals(listOf("foto10.jpg", "Foto1.jpg", "foto2.jpg"), names(By.Modified))
            assertEquals(listOf("foto2.jpg", "foto10.jpg", "Foto1.jpg"), names(By.Size))
            By.entries.forEach { assertEquals(names(it).reversed(), names(it, reversed = true)) }
        }
    }

    @Test
    fun theFingerprintTellsWhetherAnythingChanged() {
        onlyHere()
        file("a.jpg")
        val inside = file("dentro/b.jpg").parentFile!!
        connect().use { browser ->
            val before = browser.read(path(files), RemoteOrder(By.Modified)).fingerprint!!
            assertEquals("the server hashes the same text that it sent", before, browser.fingerprint(path(files), before.kind))
            file("a.jpg", size = 1, seconds = 1_600_000_001)
            assertNotEquals("one second", before, browser.fingerprint(path(files), before.kind)!!)
            assertNull("another kind says nothing", browser.fingerprint(path(files), "rows"))
            inside.setReadable(false)
            if (inside.list() == null) assertNull("a folder that cannot be read did not change", browser.fingerprint(path(inside), before.kind))
            inside.setReadable(true)
            assertNull("nor one that is gone", browser.fingerprint(path(File(files, "nada")), before.kind))
        }
    }

    @Test
    fun aServerWithoutAUsableShellIsListedAsAlways() {
        onlyHere()
        file("a.jpg", 3)
        val shells =
            mapOf<String, ((String) -> List<String>)?>(
                "no commands" to null,
                "nologin" to { _ -> sh("echo This account is currently not available.; exit 1") },
                "it greets first" to { sh("echo Hello; $it") },
                "names with marks" to { sh(it.replace("ls -", "ls -F -")) },
                "names between quotes" to { sh(if ("--zero" in it) "exit 2" else it.replace("ls -", "ls -Q -")) },
                "other sizes" to { sh(it.replace("ls -", "ls -h -")) },
                "it says nothing" to { _ -> sh("exit 0") },
            )
        for ((name, run) in shells) {
            commands.clear()
            connect(run = run).use {
                val listing = it.read(path(files), RemoteOrder(By.Name))
                assertEquals(name, listOf(RemoteItem("a.jpg", false, 3, 1_600_000_000_000)), listing.items)
                assertNull(name, listing.order)
                val asked = commands.size
                it.list(path(files))
                assertEquals("$name: not asked again", asked, commands.size)
                assertTrue("$name: no path was given to it", commands.none { command -> files.name in command })
            }
            stop()
        }
    }

    /** As many NAS do: "/fotos" for files is "/volume1/fotos" for the shell. */
    @Test
    fun aShellThatSeesOtherFoldersIsNotUsed() {
        onlyHere()
        file("tmp/a.jpg")
        connect(virtual = true).use {
            assertEquals(listOf("a.jpg"), it.list(RemotePath.parse("/tmp")).items.map { item -> item.name })
            assertEquals(emptySet<By>(), it.orders())
        }
    }

    // Other systems, by what they print

    private fun rows(kind: LsKind, text: String): List<RemoteItem> {
        val rows = LsRows(kind, Int.MAX_VALUE)
        val lines = LsText('\n'.code.toByte(), null, rows::add)
        // Cut anywhere, as the network does.
        text.toByteArray().toList().chunked(7).forEach { lines.add(it.toByteArray(), it.size) }
        assertTrue(lines.complete)
        return rows.rows()
    }

    private val expected =
        listOf(
            RemoteItem("Fotos", true, 96, 1_767_089_730_000),
            RemoteItem("IMG 1.HEIC", false, 2_345_678, 1_767_089_730_000),
            RemoteItem("lazo", false, 0, 1_767_089_730_000, link = true, target = "../otra parte"),
            RemoteItem("vieja.jpg", false, 5, 951_782_400_000),
        )

    /** Written from Apple's source and manual; nobody ran it on a Mac. */
    @Test
    fun readsWhatAMacPrints() {
        val seconds =
            """
            total 4584
            drwxr-xr-x@  3 501  20       96 1767089730 Fotos
            -rw-r--r--+  1 501  20  2345678 1767089730 IMG 1.HEIC
            lrwxr-xr-x   1 501  20       13 1767089730 lazo -> ../otra parte
            -rw-------   1 501  20        5 951782400 vieja.jpg

            """.trimIndent()
        assertEquals(expected, rows(LsKind.BsdSeconds, seconds))
        val words =
            """
            total 4584
            drwxr-xr-x@  3 501  20       96 Dec 30 10:15:30 2025 Fotos
            -rw-r--r--+  1 501  20  2345678 Dec 30 10:15:30 2025 IMG 1.HEIC
            lrwxr-xr-x   1 501  20       13 Dec 30 10:15:30 2025 lazo -> ../otra parte
            -rw-------   1 501  20        5 Feb 29 00:00:00 2000 vieja.jpg

            """.trimIndent()
        assertEquals(expected, rows(LsKind.BsdWords, words))
    }

    @Test
    fun readsWhatTheOthersPrint() {
        val gnu =
            """
            total 2300
            drwxr-xr-x. 2 1000 1000      96 2025-12-30 11:15:30.123456789 +0100 Fotos
            -rw-r--r--  1 1000 1000 2345678 2025-12-30 05:45:30.000000000 -0430 IMG 1.HEIC
            lrwxrwxrwx  1 1000 1000      13 2025-12-30 10:15:30.5 +0000 lazo -> ../otra parte
            crw-rw-rw-  1    0    0    1, 3 2025-12-30 10:15:30.5 +0000 null
            prw-r--r--  1    0    0       0 2025-12-30 10:15:30.5 +0000 tubo
            -rw-------  1 1000 1000       5 2000-02-29 00:00:00.000000000 +0000 vieja.jpg

            """.trimIndent()
        assertEquals(expected, rows(LsKind.Full, gnu))
        assertEquals("BusyBox", expected, rows(LsKind.Full, gnu.replace(Regex("(:\\d\\d)\\.\\d+"), "$1")))
    }

    @Test
    fun whatIsNotARowEndsIt() {
        val good = "-rw-r--r-- 1 0 0 5 2026-01-01 00:00:00 +0000 a.jpg"
        assertEquals(1, rows(LsKind.Full, "total 0\n$good\n").size)
        for (bad in
            listOf(
                "$good\n", "Welcome\ntotal 0\n$good\n", "total 0\nb.jpg\n", "total 0\n\n", "total 0\n-????????? ? ? ? ? ? a.jpg\n",
                "total 0\n" + good.replace(" 5 ", " 5K ") + "\n", "total 0\n" + good.replace("-01-01", "-13-01") + "\n",
                "total 0\n" + good.removeSuffix("a.jpg") + "\n",
                // Which arrow is the one of the link cannot be known.
                "total 0\nlrwxrwxrwx 1 0 0 0 2026-01-01 00:00:00 +0000 a -> b -> c\n",
            )) assertThrows(bad, LsRows.Unreadable::class.java) { rows(LsKind.Full, bad) }
    }

    private val appleUsage = "usage: ls [-@ABCFGHILOPRSTUWXabcdefghiklmnopqrstuvwxy1%,] [--color=when] [-D format] [file ...]"

    @Test
    fun theKindIsKnownByHowItComplains() {
        val apple = "ls: unrecognized option `--full-time'\n$appleUsage\n"
        assertEquals(LsKind.BsdSeconds, LsCommand.bsd(apple))
        assertEquals(LsKind.BsdWords, LsCommand.bsd(apple.replace(" [-D format]", "")))
        assertNull(LsCommand.bsd("ls: unrecognized option '--zero'\nTry 'ls --help' for more information.\n"))
        assertNull(LsCommand.bsd("ls: unrecognized option: zero\nBusyBox v1.38.0 multi-call binary.\n\nUsage: ls [-1AaCxdLHRFplinshrSXvctu] [-w WIDTH] [FILE]...\n"))
        // There -v is taken and does not sort.
        val mac = LsCommand(LsKind.BsdSeconds, natural = false)
        assertEquals(setOf(By.ExactName, By.Modified, By.Size), mac.orders)
        assertEquals("LC_ALL=C ls -lnA -D '%s' -t -r -- '/a/'", mac.rows("'/a/'", RemoteOrder(By.Modified, reversed = true)))
        assertEquals("LC_ALL=C TZ=UTC0 ls -lnA -T -- '/a/'", mac.copy(kind = LsKind.BsdWords).rows("'/a/'", RemoteOrder(By.ExactName)))
    }

    /** A Mac played by a script: it refuses the long options, and gives its own rows when asked in its way. */
    @Test
    fun aMacIsAskedInItsOwnWay() {
        onlyHere()
        file("foto10.jpg", 3)
        file("foto2.jpg", 3, 1_600_000_100)
        val mac = { text: String ->
            if ("--full-time" in text) sh("echo '$appleUsage' >&2; exit 1") else sh(text.replace("-D '%s'", "--time-style=+%s"))
        }
        connect(run = mac).use {
            assertEquals(setOf(By.ExactName, By.Modified, By.Size), it.orders())
            assertEquals(listOf("foto2.jpg", "foto10.jpg"), it.read(path(files), RemoteOrder(By.Modified)).items.map { item -> item.name })
            val natural = it.read(path(files), RemoteOrder(By.Name))
            assertNull("it did not sort like that and does not say so", natural.order)
            assertEquals(2, natural.items.size)
        }
        assertTrue(commands.none { " -v" in it && "--full-time" !in it })
    }

    @Test
    fun aRefusedFolderIsNotAnEmptyOne() {
        onlyHere()
        file("a.jpg")
        File(files, "vacia").mkdir()
        val refused = { text: String -> sh(if (files.path in text) "echo 'ls: x: Operation not permitted' >&2; exit 1" else text) }
        connect(run = refused).use {
            val error = assertThrows(RemoteStorageException::class.java) { it.list(path(File(files, "vacia"))) }
            assertEquals(RemoteFailure.PERMISSION, error.failure)
            assertEquals("what SFTP does give is shown", 2, it.list(path(files)).items.size)
        }
    }

    @Test
    fun whileTheServerIsStillSortingTheFirstNamesAreGiven() {
        onlyHere()
        repeat(300) { File(files, "IMG_$it.jpg").createNewFile() }
        val slow = { text: String -> sh(if (files.path in text) "sleep 4; $text" else text) }
        connect(run = slow).use { browser ->
            val parts = mutableListOf<RemoteRows>()
            val all = browser.read(path(files), RemoteOrder(By.Name)) { parts += it }
            assertTrue("something came before the server was done", parts.first().loose)
            assertTrue(parts.first().size in 1..300)
            assertEquals("the end is the sorted folder", 300, all.items.size)
            assertEquals(RemoteOrder(By.Name), all.order)
            assertEquals("IMG_0.jpg", all.items.first().name)
            assertEquals("and the connection goes on", 300, browser.list(path(files)).items.size)
        }
    }

    @Test
    fun bigFoldersComeInPartsAndCanBeCut() {
        onlyHere()
        repeat(12_000) { File(files, "IMG_$it.jpg").createNewFile() }
        connect().use { browser ->
            val parts = mutableListOf<Int>()
            val all = browser.read(path(files), RemoteOrder(By.Name)) { parts += it.size }
            assertEquals(listOf(200, 1_000, 5_000, 10_000), parts)
            assertEquals(12_000, all.items.size)
            assertNotNull(all.fingerprint)
            val some = browser.read(path(files), RemoteOrder(By.Name), limit = 100)
            assertEquals(listOf(true, 100, "IMG_99.jpg"), listOf(some.truncated, some.items.size, some.items.last().name))
            assertNull("not of the whole folder", some.fingerprint)
            assertThrows(RemoteStorageException::class.java) {
                browser.read(path(files)) { throw RemoteStorageException(RemoteFailure.CANCELLED) }
            }
            assertEquals("and the connection goes on", 12_000, browser.list(path(files)).items.size)
        }
    }
}
