package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "All files" says over the photos, and what happens after adding an album. */
class RemoteSearchNoticeTest {
    private val album = RemotePath.parse("/photos")
    private val photo = RemoteMediaRef("s", album.child("a.jpg"), 1, 1, MediaKind.Image)
    private val found = RemoteLibraryState("s", album, media = listOf(photo))
    private val done = found.copy(running = false, complete = true)
    private val left = listOf(RemoteLeftOut(album.child("x"), RemoteLeftOut.Reason.Link))

    @Test
    fun saysOnlyWhatIsWorthSaying() {
        assertNull(RemoteLibraryState("s", album).notice())
        assertNull(RemoteLibraryState("s", album, running = false, problem = RemoteProblem.Connection).notice())
        assertEquals(RemoteSearchNotice.Searching, found.copy(leftOut = left).notice())
        assertEquals(RemoteSearchNotice.Problem, done.copy(problem = RemoteProblem.Connection).notice())
        assertEquals(RemoteSearchNotice.Missing, done.copy(leftOut = left).notice())
        assertEquals(RemoteSearchNotice.Missing, done.copy(full = true).notice())
        assertNull(done.notice())
        assertEquals(RemoteSearchNotice.News, done.copy(leftOut = left).notice(RemoteNews(2)))
        assertEquals(RemoteSearchNotice.Searching, found.notice(RemoteNews(2)))
    }

    @Test
    fun aFolderSaysOneThingAtATime() {
        val folder = RemoteFolderState("s", album, loading = false)
        val ahead = RemoteLoadAheadState("s", album, done = 1, total = 5)
        assertNull(remoteFolderNotice(folder, null))
        assertEquals(RemoteFolderNotice.Thumbnails(1, 5), remoteFolderNotice(folder, ahead))
        assertNull("of another folder", remoteFolderNotice(folder, ahead.copy(folder = album.child("x"))))
        assertNull("it ended", remoteFolderNotice(folder, ahead.copy(done = 5)))
        val news = folder.copy(news = RemoteNews(3))
        assertEquals(RemoteFolderNotice.News(news.news!!), remoteFolderNotice(news, ahead))
        assertEquals(RemoteFolderNotice.Reading, remoteFolderNotice(news.copy(loading = true), ahead))
        assertEquals(RemoteFolderNotice.Connecting, remoteFolderNotice(news.copy(loading = true, connecting = true), ahead))
    }

    @Test
    fun newsAreSaidOnce() {
        val state = RemoteSearchNoticeState()
        val news = RemoteNews(3)
        assertEquals(news, state.unsaid(news))
        state.said(news)
        assertNull(state.unsaid(news))
        assertEquals(3, state.unsaid(RemoteNews(3))?.added)
    }

    @Test
    fun whatIsUnderWayIsWrittenUntilThePersonMakesItSmall() {
        val state = RemoteSearchNoticeState()
        assertTrue(state.isOpen(RemoteSearchNotice.Searching))
        assertTrue(state.isOpen(RemoteSearchNotice.Problem))
        assertFalse(state.isOpen(RemoteSearchNotice.Missing))
        state.toggle(RemoteSearchNotice.Searching)
        assertFalse(state.isOpen(RemoteSearchNotice.Searching))
        state.close(generation = 2)
        assertTrue(state.isClosed(RemoteSearchNotice.Missing, 2))
        assertFalse(state.isClosed(RemoteSearchNotice.Missing, 3))
        assertFalse(state.isClosed(RemoteSearchNotice.Problem, 2))
    }

    @Test
    fun anAlbumIsAddedOnce() {
        val first = RemoteAlbum(connectionId = "s", path = album, name = "Photos")
        val again = first.copy(id = "other", name = "Again")
        val elsewhere = first.copy(id = "elsewhere", connectionId = "t")
        val data = RemoteAlbumsData().withAlbums(listOf(first))
        assertEquals(data, data.withAlbums(listOf(again)))
        assertEquals(listOf(first, elsewhere), data.withAlbums(listOf(again, elsewhere)).albums)
    }
}
