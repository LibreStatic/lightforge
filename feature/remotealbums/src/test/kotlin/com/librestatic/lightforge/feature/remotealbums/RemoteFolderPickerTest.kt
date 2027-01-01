package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteFolderPickerTest {
    private val home = RemotePath(listOf("home"))
    private val ana = home.child("ana")

    /** The screen around the picker: starts a reading each time there is one, instead of the one before. */
    private inner class Screen(private val scope: TestScope) {
        val picker = RemoteFolderPicker(RemotePath.Root) { scope.currentTime }
        val asked = mutableListOf<RemotePath>()
        var takes = 0L
        var fails = false
        var place = RemoteFolderPicker.Place()
        private var turn = -1
        private var job: Job? = null

        fun settle() {
            if (turn != picker.turn) {
                turn = picker.turn
                job?.cancel()
                job = scope.launch {
                    picker.read(
                        read = {
                            asked += it
                            delay(takes)
                            if (fails) throw RemoteStorageException(RemoteFailure.PERMISSION)
                            listOf(RemoteFolderChoice("in ${it.name}")) + List(30) { number -> RemoteFolderChoice("ana$number") }
                        },
                        place = { place },
                        rowOf = { shown, path -> 4 + shown.folders.indexOfFirst { shown.folder.child(it.name) == path } },
                        move = { place = it },
                    )
                }
            }
            scope.runCurrent()
        }

        fun opened(path: RemotePath) {
            scope.advanceTimeBy(1_000)
            picker.open(path)
            settle()
        }
    }

    @Test
    fun aQuickAnswerNeverShowsTheSignAndTheOldListStaysUntilThen() = runTest {
        val screen = Screen(this).apply { settle() }
        val before = screen.picker.shown
        screen.takes = 299
        screen.opened(home)
        while (screen.picker.shown == before) {
            assertFalse(screen.picker.waiting)
            assertEquals(RemotePath.Root, screen.picker.folder)
            advanceTimeBy(1)
            runCurrent()
        }
        assertEquals(home, screen.picker.folder)
        assertEquals("in home", screen.picker.shown!!.folders.first().name)
        advanceTimeBy(10_000)
        runCurrent()
        assertFalse(screen.picker.waiting)
    }

    @Test
    fun aSlowAnswerShowsTheSignOverTheOldList() = runTest {
        val screen = Screen(this).apply { settle() }
        val before = screen.picker.shown
        screen.takes = 2_000
        screen.opened(home)
        advanceTimeBy(301)
        assertTrue(screen.picker.waiting)
        assertEquals(before, screen.picker.shown)
        advanceTimeBy(1_700)
        assertFalse(screen.picker.waiting)
        assertEquals(home, screen.picker.folder)
    }

    @Test
    fun aFailureKeepsTheListAndCanBeTriedAgain() = runTest {
        val screen = Screen(this).apply { settle() }
        val before = screen.picker.shown
        screen.fails = true
        screen.opened(home)
        assertEquals(before, screen.picker.shown)
        assertEquals(home, screen.picker.failure!!.folder)
        assertFalse(screen.picker.waiting)
        screen.fails = false
        screen.picker.retry()
        screen.settle()
        assertNull(screen.picker.failure)
        assertEquals(home, screen.picker.folder)
    }

    @Test
    fun theFirstFolderCanFailAndBeTriedAgain() = runTest {
        val screen = Screen(this).apply { fails = true; settle() }
        assertNull(screen.picker.shown)
        screen.fails = false
        screen.picker.retry()
        screen.settle()
        assertEquals(RemotePath.Root, screen.picker.shown!!.folder)
    }

    @Test
    fun aDoubleTapOpensOneFolder() = runTest {
        val screen = Screen(this).apply { settle() }
        screen.takes = 50
        screen.opened(home)
        // While it is being read, on the same row.
        screen.picker.open(home)
        screen.settle()
        advanceTimeBy(60)
        assertEquals(home, screen.picker.folder)
        // The new list is already there: the row under the finger is another one.
        screen.picker.open(ana)
        screen.settle()
        advanceTimeBy(100)
        assertEquals(home, screen.picker.folder)
        assertEquals(listOf(RemotePath.Root, home), screen.asked)
        screen.opened(ana)
        advanceTimeBy(100)
        assertEquals(ana, screen.picker.folder)
    }

    @Test
    fun goingUpReturnsToThePlaceOfTheFolder() = runTest {
        val screen = Screen(this).apply { settle() }
        screen.place = RemoteFolderPicker.Place(12, 34)
        screen.opened(home)
        assertEquals(RemoteFolderPicker.Place(), screen.place)
        screen.picker.goUp(RemotePath.Root)
        screen.settle()
        assertEquals(RemoteFolderPicker.Place(12, 34), screen.place)
    }

    @Test
    fun goingUpToAFolderNotSeenYetShowsWhereItCameFrom() = runTest {
        val screen = Screen(this).apply { settle() }
        screen.opened(home.child("ana20"))
        screen.picker.goUp(home)
        screen.settle()
        assertEquals(RemoteFolderPicker.Place(4 + 21 - 2), screen.place)
    }

    @Test
    fun backStopsWhatIsBeingOpened() = runTest {
        val screen = Screen(this).apply { settle() }
        assertFalse(screen.picker.stay())
        screen.takes = 5_000
        screen.opened(home)
        advanceTimeBy(400)
        assertTrue(screen.picker.stay())
        screen.settle()
        advanceTimeBy(10_000)
        assertFalse(screen.picker.waiting)
        assertEquals(RemotePath.Root, screen.picker.folder)
        screen.takes = 0
        screen.opened(home)
        assertEquals(home, screen.picker.folder)
    }
}
