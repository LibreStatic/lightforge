package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosSort
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteJoinedTest {
    @get:Rule val temporary = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob())
    private val servers = mapOf("a" to FakeServer(), "b" to FakeServer())

    @After fun end() = scope.cancel()

    private fun joined(answers: (String) -> Boolean = { true }): RemoteJoined {
        val sessions = RemoteSessions(waits = listOf(0L), patience = emptyList()) { id, _ -> if (answers(id)) servers.getValue(id).connect() else throw java.net.ConnectException("off") }
        val folders =
            RemoteFolders(sessions, RemoteFolderCache(temporary.root.resolve("f")), RemoteFileTypes(temporary.root.resolve("t"), sessions))
        return RemoteJoined(scope, { files ->
            RemoteLibrary(scope, Dispatchers.IO, folders, sessions, { true }, RemoteLibrary.Limits(files = files, retryMillis = 20, publishMillis = 10))
        })
    }

    private fun RemoteJoined.result(vararg albums: Pair<String, String>) = runBlocking {
        open("*", albums.map { RemoteJoinedPart(it.first, RemotePath.parse(it.second)) })
        withTimeout(20_000) { state.first { it != null && !it.running }!! }
    }

    private fun RemoteLibraryState.names() = media.map { it.connectionId + it.path }.sorted()

    @Test
    fun albumsOfSeveralServersAreOneList() {
        servers.getValue("a").file("/one/x.jpg", JpegHead)
        servers.getValue("a").file("/two/y.jpg", JpegHead)
        servers.getValue("a").file("/other/z.jpg", JpegHead)
        servers.getValue("b").file("/one/x.jpg", JpegHead)
        val state = joined().result("a" to "/one", "a" to "/two", "b" to "/one")
        assertEquals("nothing outside the albums", listOf("a/one/x.jpg", "a/two/y.jpg", "b/one/x.jpg"), state.names())
        assertTrue(state.complete)
    }

    @Test
    fun anAlbumInsideAnotherIsNotShownTwice() {
        servers.getValue("a").file("/one/x.jpg", JpegHead)
        servers.getValue("a").file("/one/in/y.jpg", JpegHead)
        assertEquals(listOf("a/one/in/y.jpg", "a/one/x.jpg"), joined().result("a" to "/one", "a" to "/one/in").names())
    }

    @Test
    fun aServerThatIsOffShowsWhatIsSavedAndLeavesTheOthersAlone() {
        servers.getValue("a").file("/one/x.jpg", JpegHead)
        servers.getValue("b").file("/one/y.jpg", JpegHead)
        joined().result("b" to "/one")
        val state = joined { it == "a" }.result("a" to "/one", "b" to "/one")
        assertEquals(listOf("a/one/x.jpg", "b/one/y.jpg"), state.names())
        assertTrue(state.problem != null && !state.complete)
    }

    @Test
    fun whileOneIsReadAProblemOfAnotherWaits() {
        val off = RemoteLibraryState("a", RemotePath.Root, running = false, problem = RemoteProblem.NotFound)
        assertNull(joined("*", listOf(off, null), waiting = true, maxFiles = 10).problem)
        assertEquals(RemoteProblem.NotFound, joined("*", listOf(off), waiting = false, maxFiles = 10).problem)
    }

    @Test
    fun theSameFileInTwoServersHasTwoPlaces() {
        fun ref(server: String) = RemoteMediaRef(server, RemotePath.parse("/one/x.jpg"), 1, 1_700_000_000_000, MediaKind.Image)
        for (sort in PhotosSort.entries - PhotosSort.Random) {
            val timeline = RemoteTimeline.of(listOf(ref("b"), ref("a")), RemoteLibraryView(sort = sort), ZoneOffset.UTC)
            assertEquals(sort.name, listOf(ref("b")), timeline.around(ref("b"), 0))
            assertEquals(sort.name, listOf(ref("a")), timeline.around(ref("a"), 0))
        }
    }
}
