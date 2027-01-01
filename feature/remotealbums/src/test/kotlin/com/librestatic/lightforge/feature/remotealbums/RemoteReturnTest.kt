package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.lazy.grid.LazyGridState
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What coming back to a folder does. */
class RemoteReturnTest {
    private val folder = RemoteScreen.Folder("c", RemotePath(listOf("DCIM")))
    private val shown = RemoteFolderState("c", folder.path, loading = false)

    @Test
    fun aFolderThatIsThereIsNotReadAgain() {
        assertFalse(mustRead(folder, shown, stopped = false))
    }

    @Test
    fun afterAllFilesItsThumbnailsGoOn() {
        assertTrue(mustRead(folder, shown, stopped = true))
    }

    @Test
    fun anotherFolderOrAProblemIsRead() {
        assertTrue(mustRead(folder, null, stopped = false))
        assertTrue(mustRead(folder, shown.copy(path = RemotePath.Root), stopped = false))
        assertTrue(mustRead(folder, shown.copy(connectionId = "d"), stopped = false))
        assertTrue(mustRead(folder, shown.copy(problem = RemoteProblem.Connection), stopped = false))
    }

    @Test
    fun aFolderThatWasReadLongAgoIsReadAgain() {
        val read = shown.copy(content = RemoteFolder(emptyList(), emptyList(), truncated = false, readAtMillis = 1_000))
        assertFalse(mustRead(folder, read, stopped = false, now = 1_000 + RefreshAfterMillis - 1))
        assertTrue(mustRead(folder, read, stopped = false, now = 1_000 + RefreshAfterMillis))
        assertTrue(mustRead(folder, read, stopped = false, now = 1_000 + CompareAfterMillis, after = refreshAfterMillis(RemoteServerSort.Ls)))
        assertFalse(mustRead(folder, read, stopped = false, now = 1_000 + CompareAfterMillis, after = refreshAfterMillis(RemoteServerSort.None)))
        assertFalse("it is being read", read.copy(loading = true).isOld(1_000 + RefreshAfterMillis))
        assertFalse("the clock went back", read.isOld(0))
    }

    @Test
    fun readingAgainStopsSayingThatThePasswordIsMissing() {
        for (missing in listOf(RemoteProblem.PasswordMissing, RemoteProblem.KeyMissing)) {
            assertNull(shown.copy(problem = missing).readingAgain(connecting = true).problem)
        }
        val refused = shown.copy(problem = RemoteProblem.Password).readingAgain(connecting = false)
        assertEquals(RemoteProblem.Password, refused.problem)
        assertTrue(refused.loading)
    }

    @Test
    fun aFolderThatIsGoneIsLookedForAgainByItself() {
        assertTrue(shown.copy(problem = RemoteProblem.NotFound).isGone)
        assertFalse("already looking", shown.copy(problem = RemoteProblem.NotFound, loading = true).isGone)
        assertFalse(shown.copy(problem = RemoteProblem.Password).isGone)
        assertFalse(shown.isGone)
    }

    @Test
    fun aFolderThatWasLeftKeepsItsPlaceButNotItsGrid() {
        val place = RemoteFolderPlaces()[folder].grid
        val grid = LazyGridState(120, 35)
        place.leave(grid)
        val back = place.open()
        assertNotSame(grid, back)
        assertEquals(120, back.firstVisibleItemIndex)
        assertEquals(35, back.firstVisibleItemScrollOffset)
        assertNotSame("nothing keeps the one on screen", back, place.open())
        // Any field that could hold a grid, and with it every photo of the folder. The name of the first photo cannot.
        assertTrue(GridPlace::class.java.declaredFields.all { it.type.isPrimitive || it.type == String::class.java })
    }

    @Test
    fun theSamePhotosReadAgainAreNotComparedOneByOne() {
        val media = listOf(RemoteMediaRef("c", RemotePath(listOf("a.jpg")), 1, 1, MediaKind.Image))
        val shown = ShownMedia(media)
        assertFalse(shown == ShownMedia(media.toList()))
        assertTrue(shown == shown)
        assertEquals(media, shown.toList())
    }

    @Test
    fun theViewerOnlyGetsThePhotosAround() {
        val media = List(20_000) { RemoteMediaRef("c", RemotePath(listOf("$it.jpg")), 1, 1, MediaKind.Image) }
        assertEquals(media.subList(9_700, 10_301), media.near(media[10_000], 300))
        assertEquals(media.subList(0, 303), media.near(media[2], 300))
        assertEquals(media.subList(19_699, 20_000), media.near(media.last(), 300))
        val other = RemoteMediaRef("c", RemotePath(listOf("b", "1.jpg")), 1, 1, MediaKind.Image)
        assertEquals("one that a link led to is in another folder", listOf(other), media.near(other, 300))
    }

    @Test
    fun aFolderIsFoundAsItWasLeft() {
        val places = RemoteFolderPlaces()
        val place = places[folder]
        place.allFolders.value = true
        places[folder.copy(path = RemotePath.Root)]
        assertSame(place, places[folder.copy()])
        assertTrue(places[folder].allFolders.value)
        places.forget()
        assertNotSame(place, places[folder])
    }
}
