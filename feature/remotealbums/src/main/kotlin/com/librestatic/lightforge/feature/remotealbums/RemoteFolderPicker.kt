package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.io.IOException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Goes through the folders of a server to choose some. The folder on screen stays, with its list and its place, until
 * the next one was read; then everything changes at once. A quick answer shows no sign of waiting at all.
 */
internal class RemoteFolderPicker(private val start: RemotePath, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    data class Shown(val folder: RemotePath, val folders: List<RemoteFolderChoice>)

    /** Where a list is: its first row and how much of it is out of sight. */
    data class Place(val row: Int = 0, val offset: Int = 0)

    data class Failure(val folder: RemotePath, val problem: RemoteProblem)

    /** Null until the first folder was read. */
    var shown by mutableStateOf<Shown?>(null)
        private set

    /** The open folder. Another one that is being read is not open yet. */
    val folder: RemotePath
        get() = shown?.folder ?: start

    /** The answer takes long enough to say so. */
    var waiting by mutableStateOf(false)
        private set

    var failure by mutableStateOf<Failure?>(null)
        private set

    /** Changes each time there is something new to [read], or nothing any more. */
    var turn by mutableIntStateOf(0)
        private set

    private var opening: RemotePath? = start
    private var shownAt = Long.MIN_VALUE / 2
    private val places = HashMap<RemotePath, Place>()

    /** From a row. The second tap of a double one does nothing, also when the next list is already under the finger. */
    fun open(path: RemotePath) {
        if (now() - shownAt >= DoubleTapMillis) go(path)
    }

    fun goUp(path: RemotePath) = go(path)

    private fun go(path: RemotePath) {
        if (path == opening) return
        failure = null
        opening = path
        turn++
    }

    fun retry() {
        failure?.let { go(it.folder) }
    }

    /** Stops opening a folder and stays in this one. False when there was nothing to stop. */
    fun stay(): Boolean {
        if (opening == null || shown == null) return false
        opening = null
        turn++
        return true
    }

    /**
     * Reads the folder that was asked for, if there is one. [place] tells where the list is and [move] takes it to where
     * the new one starts: the top or, going up, the place where it was. [rowOf] is the row of a folder in a list.
     */
    suspend fun read(
        read: suspend (RemotePath) -> List<RemoteFolderChoice>,
        place: () -> Place,
        rowOf: (Shown, RemotePath) -> Int,
        move: (Place) -> Unit,
    ) {
        val path = opening ?: return
        try {
            val next =
                coroutineScope {
                    val sign = launch {
                        delay(WaitingMillis)
                        waiting = true
                    }
                    try {
                        Shown(path, read(path))
                    } finally {
                        sign.cancel()
                    }
                }
            val before = shown
            if (before != null) places[before.folder] = place()
            shown = next
            shownAt = now()
            move(if (before != null && path != before.folder && path.contains(before.folder)) backTo(next, before.folder, rowOf) else Place())
        } catch (error: IOException) {
            failure = Failure(path, RemoteProblem.of(error))
        } finally {
            waiting = false
        }
        opening = null
    }

    private fun backTo(next: Shown, from: RemotePath, rowOf: (Shown, RemotePath) -> Int): Place =
        places[next.folder] ?: rowOf(next, RemotePath(from.segments.take(next.folder.segments.size + 1))).let { row ->
            // With some rows above, so that it is clear where in the list it is.
            if (row > RowsAtTop) Place(row - RowsAbove) else Place()
        }

    internal companion object {
        const val WaitingMillis = 300L
        const val DoubleTapMillis = 300L
        private const val RowsAtTop = 6
        private const val RowsAbove = 2
    }
}
