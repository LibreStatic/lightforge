package com.librestatic.lightforge.feature.remotealbums

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteEmptyFoldersTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val sessions = RemoteSessions(waits = listOf(0L), patience = emptyList()) { _, _ -> server.connect() }
    private var showHidden = false
    private var leftOut = emptySet<RemotePath>()
    private val folders by lazy {
        RemoteFolders(
            sessions, RemoteFolderCache(folder.root.resolve("f")), RemoteFileTypes(folder.root.resolve("t"), sessions),
            showHidden = { showHidden }, leftOut = { leftOut },
        )
    }
    private val album = RemotePath.parse("/a")

    private fun folder(path: String) = path.also { server.entries["/a"] = null; server.entries[it] = null }

    private fun read(vararg paths: String) = paths.forEach { runCatching { folders.load("s", RemotePath.parse(it)) } }

    private fun empty(keepOthers: Boolean = false) = folders.emptyOnes("s", album, keepOthers)

    @Test
    fun onlyAWholeBranchThatWasReadIsEmpty() {
        folder("/a/none")
        folder("/a/deep")
        folder("/a/deep/one")
        folder("/a/deep/one/two")
        folder("/a/unread")
        server.file("/a/photos/in/1.jpg", JpegHead)
        read("/a", "/a/none", "/a/deep", "/a/deep/one", "/a/photos", "/a/photos/in")
        assertEquals(setOf("none"), empty())
        val asked = server.asked.size
        read("/a/deep/one/two")
        assertEquals(setOf("none", "deep"), empty())
        assertTrue(folders.isEmpty("s", RemotePath.parse("/a/deep"), false) && !folders.isEmpty("s", RemotePath.parse("/a/photos"), false))
        assertEquals("nothing else was asked for", asked + 1, server.asked.size)
    }

    @Test
    fun whatIsLeftOutFollowsTheSettingAndWhatThePersonDid() = runTest {
        folder("/a/none")
        folder("/a/new")
        folder("/a/later")
        read("/a", "/a/none", "/a/new")
        val question = MutableStateFlow<RemoteEmptyQuestion?>(RemoteEmptyQuestion("s", setOf(album), hides = true, keepOthers = false, made = setOf(album.child("new"))))
        var told: RemoteEmptyFolders? = null
        val io = StandardTestDispatcher(testScheduler)
        val watching = launch { folders.watchEmpty(question, io) { told = it } }
        fun out(): Set<String>? {
            testScheduler.advanceTimeBy(2_000)
            return told?.of("s", album)
        }
        assertEquals("the one just made stays", setOf("none"), out())
        read("/a/later")
        assertEquals("found out while it is on screen", setOf("none", "later"), out())
        server.file("/a/none/1.jpg", JpegHead)
        folders.load("s", album.child("none"), maxAgeMillis = 0)
        assertEquals("it has a photo now", setOf("later"), out())
        question.value = question.value!!.copy(made = emptySet())
        assertEquals("the person went away", setOf("later", "new"), out())
        question.value = question.value!!.copy(shown = setOf(album))
        assertEquals("asked to see them", emptySet<String>(), out())
        question.value = question.value!!.copy(shown = emptySet(), hides = false)
        assertEquals("the setting", emptySet<String>(), out())
        assertEquals("another server", null, told?.of("other", album))
        watching.cancel()
    }

    @Test
    fun musicCountsAndOtherFilesOnlyWhereTheyAreKept() {
        server.file("/a/music/1.mp3", "ID3".toByteArray())
        server.file("/a/papers/1.pdf", "%PDF".toByteArray())
        read("/a", "/a/music", "/a/papers")
        assertEquals("what is in them was not looked at yet", emptySet<String>(), empty())
        for (name in listOf("music/1.mp3", "papers/1.pdf")) {
            val at = RemotePath.parse("/a/$name")
            folders.findTypes("s", at.parent!!, folders.saved("s", at.parent!!)!!.unchecked)
        }
        assertEquals(setOf("papers"), empty())
        assertEquals(emptySet<String>(), empty(keepOthers = true))
    }

    @Test
    fun whatCouldNotBeReadIsNotEmpty() {
        folder("/a/forbidden")
        folder("/a/up/forbidden")
        folder("/a/up")
        folder("/a/cut")
        folder("/a/linked")
        server.entries["/a/linked/away"] = null
        server.links["/a/linked/away"] = "/z"
        server.entries["/z"] = null
        server.tellsLinks = true
        server.forbidden += listOf("/a/forbidden", "/a/up/forbidden")
        server.before = { if (it == "/a/cut") throw RemoteStorageException(RemoteFailure.CONNECTION) }
        read("/a", "/a/forbidden", "/a/up", "/a/up/forbidden", "/a/cut", "/a/linked")
        assertEquals(emptySet<String>(), empty())
    }

    @Test
    fun hiddenFoldersCountWhereTheyAreShown() {
        server.file("/a/x/.secret/1.jpg", JpegHead)
        read("/a", "/a/x", "/a/x/.secret")
        assertEquals(setOf("x"), empty())
        showHidden = true
        assertEquals(emptySet<String>(), empty())
    }

    @Test
    fun whatThePersonLeftOutIsThere() {
        server.file("/a/x/out/1.jpg", JpegHead)
        read("/a", "/a/x")
        leftOut = setOf(RemotePath.parse("/a/x/out"))
        assertEquals(emptySet<String>(), empty())
    }

    @Test
    fun theFirstPhotoBringsItBack() {
        folder("/a/x")
        folder("/a/x/in")
        read("/a", "/a/x", "/a/x/in")
        assertEquals(setOf("x"), empty())
        val before = folders.changes.value
        server.file("/a/x/in/1.jpg", JpegHead)
        read("/a/x/in")
        assertEquals(emptySet<String>(), empty())
        assertTrue(folders.changes.value != before)
        server.entries.remove("/a/x/in/1.jpg")
        read("/a/x/in")
        assertEquals(setOf("x"), empty())
    }

    @Test
    fun aNewDateSeenFromAboveIsEnoughToShowIt() {
        folder("/a/x")
        server.dates["/a/x"] = 5_000
        server.folderTimes = true
        read("/a", "/a/x")
        assertEquals(setOf("x"), empty())
        server.file("/a/x/1.jpg", JpegHead)
        server.dates["/a/x"] = 9_000
        read("/a")
        assertEquals("before the folder itself is read", emptySet<String>(), empty())
        assertFalse(folders.isEmpty("s", RemotePath.parse("/a/x"), false))
    }

    @Test
    fun oneThatIsTooLongToListIsNotEmpty() {
        folder("/a/x")
        read("/a")
        RemoteFolderCache(folder.root.resolve("f")).write(
            "s", RemotePath.parse("/a/x"), com.librestatic.lightforge.core.remotestorage.browse.RemoteListing(emptyList(), truncated = true), 1,
        )
        assertEquals(emptySet<String>(), empty())
    }
}
