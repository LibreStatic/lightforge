package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.newTimelineDensityState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where the list of a folder was left: the first photo in sight and how far its top was from the top of the list. */
internal class RemoteTimelinePlace(val view: RemoteLibraryView, val ref: RemoteMediaRef, val top: Int)

/**
 * The rows of the "All files" that is on screen, and where the ones of the other folders were left. The photo is what is
 * remembered and not its row: what was found is shown in parts, and there can be new photos before it. Call it from the
 * main thread.
 */
internal class RemoteTimelinePlaces(private val tiles: RemoteTimelineTiles, private val scope: CoroutineScope) {
    private val mutablePager = MutableStateFlow<RemoteTimelinePager?>(null)
    val pager: StateFlow<RemoteTimelinePager?> = mutablePager.asStateFlow()

    private val left = HashMap<Pair<String, RemotePath>, RemoteTimelinePlace>()
    private var waiting: Waiting? = null

    /** The rows of [root] are not shown yet, because the photo where they were left did not come up. */
    private class Waiting(val root: Pair<String, RemotePath>, var next: RemoteTimeline) {
        var job: Job? = null
    }

    /** [running] while there can be more photos than the ones in [next]. */
    fun show(connectionId: String, root: RemotePath, next: RemoteTimeline, running: Boolean) {
        val before = mutablePager.value
        val here = connectionId to root
        if (before?.shows(connectionId, root) == true) {
            if (before.view == next.view) return before.update(next)
            // Another order or other filters are another list, which starts at the top.
            left -= here
        } else {
            keep()
            val place = left[here]?.takeIf { it.view == next.view }
            if (place != null && running && next.positionOf(place.ref) < 0) return await(here, next)
        }
        begin(here, next)
    }

    /** Nothing is on screen. What was is remembered until [forget]. */
    fun hide() {
        stopWaiting()
        keep()
    }

    private fun keep() {
        val pager = mutablePager.value ?: return
        val place = pager.place()
        if (place != null) left[pager.root] = place else if (pager.wasSeen) left -= pager.root
        pager.close()
        mutablePager.value = null
        density = pager.densityState
    }

    fun forget() {
        stopWaiting()
        left.clear()
    }

    private var density = newTimelineDensityState()

    private fun await(root: Pair<String, RemotePath>, next: RemoteTimeline) {
        waiting?.takeIf { it.root == root }?.let { return run { it.next = next } }
        stopWaiting()
        val mine = Waiting(root, next).also { waiting = it }
        mine.job =
            scope.launch {
                // A slow server can take minutes to find it again.
                delay(WaitMillis)
                if (waiting === mine) begin(root, mine.next)
            }
    }

    private fun stopWaiting() {
        waiting?.job?.cancel()
        waiting = null
    }

    private fun begin(root: Pair<String, RemotePath>, next: RemoteTimeline) {
        val before = mutablePager.value
        before?.close()
        val place = left[root]?.takeIf { it.view == next.view }
        // Last: it can be running inside the job that this cancels.
        mutablePager.value =
            RemoteTimelinePager(root.first, root.second, next, tiles, scope, before?.densityState ?: density, place)
        stopWaiting()
    }

    private companion object {
        const val WaitMillis = 1_500L
    }
}
