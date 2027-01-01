package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The list of folders beside the photos: what stays in it, and what it may ask the server for. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteFolderTreeTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private var showHidden = false
    private val folders by lazy {
        RemoteFolders(
            RemoteSessions { _, _ -> server.connect() }, RemoteFolderCache(folder.newFolder()), showHidden = { showHidden },
        )
    }
    private val root = path("/home/album")

    private fun path(text: String) = RemotePath.parse(text)

    @Before
    fun fill() {
        server.tellsLinks = true
        listOf("a/a1/1.jpg", "a/a2/1.jpg", "b/b1/1.jpg", "c/1.jpg", ".old/1.jpg").forEach { server.file("/home/album/$it") }
        server.file("/home/other/secret.jpg")
        server.entries["/home/album/b/out"] = null
        server.links["/home/album/b/out"] = "/home/other"
    }

    private fun TestScope.tree() = RemoteFolderTree(this, StandardTestDispatcher(testScheduler), folders)

    /** As the screen does: it is the one that reads the open folder. */
    private fun TestScope.open(tree: RemoteFolderTree, text: String, root: RemotePath = this@RemoteFolderTreeTest.root) {
        tree.enter("s", root, path(text))
        tree.know("s", path(text), folders.load("s", path(text)))
        advanceUntilIdle()
    }

    private fun RemoteFolderTree.lines() =
        state.value!!.rows.map { "  ".repeat(it.depth) + (if (it.link) "@" else "") + it.path.name }

    @Test
    fun openingAFolderKeepsItsSiblingsAndWhatWasExpanded() = runTest {
        val tree = tree()
        open(tree, "/home/album")
        assertEquals(listOf("album", "  a", "  b", "  c"), tree.lines())
        open(tree, "/home/album/a")
        open(tree, "/home/album/c")
        assertEquals(listOf("album", "  a", "    a1", "    a2", "  b", "  c"), tree.lines())
        assertEquals(path("/home/album/c"), tree.state.value!!.selected)
    }

    /** The app starts in "Files" or "Subfolders": no screen reads the list of the open folder. */
    @Test
    fun theOpenFolderIsReadWhereItsScreenDoesNot() = runTest {
        val tree = tree()
        tree.enter("s", root, root, listed = false)
        advanceUntilIdle()
        assertEquals(listOf("album", "  a", "  b", "  c"), tree.lines())
        tree.enter("s", root, path("/home/album/a"), listed = false)
        advanceUntilIdle()
        assertEquals(listOf("album", "  a", "    a1", "    a2", "  b", "  c"), tree.lines())
    }

    @Test
    fun emptyFoldersAreLeftOutButNeverTheWayToTheOpenOne() = runTest {
        val tree = tree()
        open(tree, "/home/album/a/a1")
        val state = tree.state.value!!
        fun shown(vararg empty: Pair<String, Set<String>>) =
            state.copy(empty = empty.associate { path(it.first) to it.second }).rows.map { it.path.name }
        assertEquals(listOf("album", "a", "a1", "a2", "c"), shown("/home/album" to setOf("b")))
        assertEquals(listOf("album", "a", "a1"), shown("/home/album" to setOf("a", "b", "c"), "/home/album/a" to setOf("a1", "a2")))
    }

    @Test
    fun aFolderIsExpandedAndClosedWithoutOpeningIt() = runTest {
        val tree = tree()
        open(tree, "/home/album")
        tree.toggle(path("/home/album/b"))
        advanceUntilIdle()
        assertEquals(listOf("album", "  a", "  b", "    b1", "    @out", "  c"), tree.lines())
        assertEquals(root, tree.state.value!!.selected)
        tree.toggle(path("/home/album/b"))
        assertEquals(listOf("album", "  a", "  b", "  c"), tree.lines())
        // Coming back from a photo is not opening the folder again.
        tree.toggle(root)
        tree.enter("s", root, root)
        assertEquals(listOf("album"), tree.lines())
    }

    @Test
    fun aHiddenFolderInsideAnotherIsUnderIt() = runTest {
        server.file("/home/album/c/.test/x.png")
        // Read and saved while hidden folders were not shown.
        folders.load("s", path("/home/album/c"))
        showHidden = true
        val tree = tree()
        open(tree, "/home/album")
        assertTrue("    .test" !in tree.lines() && "  .test" !in tree.lines())
        tree.toggle(path("/home/album/c"))
        advanceUntilIdle()
        assertTrue(tree.lines().toString(), "    .test" in tree.lines())
    }

    @Test
    fun nothingOutsideTheAlbumIsAskedFor() = runTest {
        val tree = tree()
        // Straight to a folder far inside: the way to it is read, from the folder of the album down.
        open(tree, "/home/album/b/b1")
        assertEquals(listOf("album", "  a", "  b", "    b1", "    @out", "  c"), tree.lines())
        tree.toggle(path("/home/album/b/out"))
        tree.toggle(path("/home/other"))
        tree.toggle(path("/home"))
        tree.refresh()
        advanceUntilIdle()
        assertEquals(setOf("/home/album", "/home/album/b", "/home/album/b/b1"), server.asked.toSet())
    }

    /** The open folder is another one, so only the list knows that this is a link. */
    @Test
    fun aLinkOfAnotherBranchIsKnownAsOne() = runTest {
        val tree = tree()
        open(tree, "/home/album")
        tree.toggle(path("/home/album/b"))
        advanceUntilIdle()
        open(tree, "/home/album/c")
        val state = tree.state.value!!
        assertTrue(state.throughLink(path("/home/album/b/out")))
        assertTrue(state.throughLink(path("/home/album/b/out/deeper")))
        assertFalse(state.throughLink(path("/home/album/b/b1")))
        assertFalse(state.throughLink(root))
    }

    @Test
    fun aFolderThatFailsIsTriedAgain() = runTest {
        val tree = tree()
        open(tree, "/home/album")
        server.before = { if (it.endsWith("/b")) throw RemoteStorageException(RemoteFailure.CONNECTION) }
        tree.toggle(path("/home/album/b"))
        advanceUntilIdle()
        fun row() = tree.state.value!!.rows.single { it.path.name == "b" }
        assertTrue(row().failed)
        assertFalse(row().loading)
        server.before = {}
        tree.toggle(path("/home/album/b"))
        advanceUntilIdle()
        assertFalse(row().failed)
        assertTrue(row().expanded)
    }

    @Test
    fun whatChangedOnTheServerIsReadAgain() = runTest {
        val tree = tree()
        open(tree, "/home/album")
        open(tree, "/home/album/a")
        server.file("/home/album/d/1.jpg")
        tree.changed("s", listOf(root))
        advanceUntilIdle()
        assertTrue("  d" in tree.lines())
        server.file("/home/album/e/1.jpg")
        tree.refresh()
        advanceUntilIdle()
        assertTrue("  e" in tree.lines())
    }

    /** The person chose it, so it is there whatever the switch says; the hidden folders of others are not. */
    @Test
    fun anAlbumWhoseOwnFolderIsHiddenStaysWithHiddenFoldersOff() = runTest {
        server.file("/home/album/.old/trips/2.jpg")
        server.file("/home/album/.old/.more/3.jpg")
        val hidden = path("/home/album/.old")
        val tree = tree()
        showHidden = true
        open(tree, "/home/album/.old", hidden)
        assertEquals(listOf(".old", "  .more", "  trips"), tree.lines())
        showHidden = false
        tree.forgetNames()
        assertEquals(listOf(".old"), tree.lines())
        open(tree, "/home/album/.old", hidden)
        assertEquals(listOf(".old", "  trips"), tree.lines())
        assertEquals(listOf("1.jpg"), folders.load("s", hidden).media.map { it.name })
        assertEquals("1.jpg", folders.cover("s", hidden, read = true, link = false)?.name)
        open(tree, "/home/album")
        assertEquals(listOf("album", "  a", "  b", "  c"), tree.lines())
    }
}
