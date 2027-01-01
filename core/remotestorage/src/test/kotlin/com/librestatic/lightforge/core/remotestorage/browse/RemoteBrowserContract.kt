package com.librestatic.lightforge.core.remotestorage.browse

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the app counts on, whatever the protocol. Each server serves [files] as its top folder. */
abstract class RemoteBrowserContract {
    @get:Rule val folder = TemporaryFolder()
    protected val files: File
        get() = folder.root

    protected abstract fun browse(): RemoteBrowser

    /** With everything that has a meaning in an address. */
    protected open val oddName = "50% + más #1?.jpg"

    private fun path(value: String) = RemotePath.parse(value)

    @Test
    fun listsFoldersAndFilesWithAnyName() {
        File(files, "Viaje a Córdoba").mkdir()
        File(files, oddName).writeBytes(ByteArray(7))
        browse().use { browser ->
            val listing = browser.list(RemotePath.Root)
            assertFalse(listing.truncated)
            assertEquals(
                mapOf("Viaje a Córdoba" to true, oddName to false),
                listing.items.associate { it.name to it.directory },
            )
            assertEquals(7L, listing.items.single { !it.directory }.size)
            assertEquals(7L, browser.stat(path("/$oddName"))?.size)
            assertEquals(true, browser.stat(path("/Viaje a Córdoba"))?.directory)
        }
    }

    /** Read in the wrong time zone, a photo would move to another hour and sometimes to another day. */
    @Test
    fun saysWhenAFileWasChanged() {
        val changed = System.currentTimeMillis() - 3_600_000
        File(files, "foto.jpg").apply { createNewFile() }.setLastModified(changed)
        browse().use { browser ->
            assertEquals(changed.toDouble(), browser.list(RemotePath.Root).items.single().modifiedMillis.toDouble(), 60_000.0)
        }
    }

    /** The app decides whether to show them; the folder itself and the one above it are never in the list. */
    @Test
    fun listsNamesThatStartWithADot() {
        File(files, ".privadas/.dentro").mkdirs()
        File(files, "..raro").mkdir()
        File(files, "viaje").mkdir()
        browse().use { browser ->
            assertEquals(setOf(".privadas", "..raro", "viaje"), browser.list(RemotePath.Root).items.map { it.name }.toSet())
            assertEquals(listOf(".dentro"), browser.list(path("/.privadas")).items.map { it.name })
            assertEquals(true, browser.stat(path("/.privadas"))?.directory)
        }
    }

    @Test
    fun listsAFolderInsideAnotherOnly() {
        File(files, "a/b").mkdirs()
        File(files, "a/uno.jpg").writeBytes(ByteArray(1))
        File(files, "a/b/dos.jpg").writeBytes(ByteArray(2))
        browse().use { browser ->
            assertEquals(setOf("b", "uno.jpg"), browser.list(path("/a")).items.map { it.name }.toSet())
            assertEquals(listOf("dos.jpg"), browser.list(path("/a/b")).items.map { it.name })
        }
    }

    @Test
    fun saysWhenAFolderDoesNotFit() {
        repeat(5) { File(files, "$it.jpg").createNewFile() }
        browse().use { browser ->
            val listing = browser.list(RemotePath.Root, 3)
            assertEquals(3, listing.items.size)
            assertTrue(listing.truncated)
        }
    }

    @Test
    fun missingThingsAreNotErrorsWhenAskedFor() {
        browse().use { browser ->
            assertNull(browser.stat(path("/nada.jpg")))
            assertFailure(RemoteFailure.NOT_FOUND) { browser.open(path("/nada.jpg")) }
            assertFailure(RemoteFailure.NOT_FOUND) { browser.list(path("/nada")) }
        }
    }

    @Test
    fun readsAnyPartInAnyOrder() {
        val content = ByteArray(1_500_000) { (it * 31 + it / 257).toByte() }
        File(files, "video.mp4").writeBytes(content)
        browse().use { browser ->
            browser.open(path("/video.mp4")).use { file ->
                assertEquals(content.size.toLong(), file.size)
                for ((position, length) in listOf(1_400_000 to 200_000, 0 to 10, 10 to 300_000, 700_001 to 65_537, 5 to 1)) {
                    val buffer = ByteArray(length + 3)
                    val read = file.read(position.toLong(), buffer, 3, length)
                    assertEquals(minOf(length, content.size - position), read)
                    assertArrayEquals(content.copyOfRange(position, position + read), buffer.copyOfRange(3, 3 + read))
                }
                assertEquals(-1, file.read(content.size.toLong(), ByteArray(4), 0, 4))
            }
            // The connection is still good after stopping half way.
            assertEquals(1, browser.list(RemotePath.Root).items.size)
        }
    }

    @Test
    fun uploadsWithoutReplacing() {
        val content = ByteArray(300_000) { it.toByte() }
        browse().use { browser ->
            browser.create(path("/nueva foto.jpg")).use { it.write(content) }
            assertArrayEquals(content, File(files, "nueva foto.jpg").readBytes())
            assertFailure(RemoteFailure.ALREADY_EXISTS) {
                browser.create(path("/nueva foto.jpg")).use { it.write(ByteArray(3)) }
            }
            assertArrayEquals(content, File(files, "nueva foto.jpg").readBytes())
        }
    }

    @Test
    fun movesWithoutReplacing() {
        File(files, "a.jpg").writeText("a")
        File(files, "b.jpg").writeText("b")
        File(files, "destino").mkdir()
        browse().use { browser ->
            assertFailure(RemoteFailure.ALREADY_EXISTS) { browser.move(path("/a.jpg"), path("/b.jpg")) }
            assertEquals("a", File(files, "a.jpg").readText())
            assertEquals("b", File(files, "b.jpg").readText())
            browser.move(path("/a.jpg"), path("/destino/c.jpg"))
            assertFalse(File(files, "a.jpg").exists())
            assertEquals("a", File(files, "destino/c.jpg").readText())
            browser.move(path("/destino"), path("/otro"))
            assertEquals("a", File(files, "otro/c.jpg").readText())
        }
    }

    @Test
    fun neverDeletesAFolderWithThingsInside() {
        File(files, "llena").mkdir()
        File(files, "llena/foto.jpg").writeText("x")
        browse().use { browser ->
            try {
                browser.delete(path("/llena"), directory = true)
                fail("Deleted a folder that was not empty")
            } catch (_: RemoteStorageException) {
            }
            assertTrue(File(files, "llena/foto.jpg").exists())
            browser.delete(path("/llena/foto.jpg"), directory = false)
            browser.delete(path("/llena"), directory = true)
            assertFalse(File(files, "llena").exists())
        }
    }

    @Test
    fun createsAFolderOnce() {
        browse().use { browser ->
            browser.createFolder(path("/Año nuevo"))
            assertTrue(File(files, "Año nuevo").isDirectory)
            assertFailure(RemoteFailure.ALREADY_EXISTS) { browser.createFolder(path("/Año nuevo")) }
        }
    }

    protected fun assertFailure(expected: RemoteFailure, block: () -> Unit): RemoteStorageException {
        try {
            block()
        } catch (error: RemoteStorageException) {
            assertEquals(expected, error.failure)
            return error
        }
        throw AssertionError("Expected $expected")
    }
}
