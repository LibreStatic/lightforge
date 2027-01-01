package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import java.util.BitSet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which photo of a folder gets its thumbnail next. Around what is on screen first, more in the direction in which the
 * person goes; without anything on screen, or when all of that is there, both ends of the folder and then the rest. The
 * folder can still be arriving.
 */
internal class RemoteAheadPlan(media: List<RemoteMediaRef>, private val room: Int, arriving: Boolean = false) {
    private class Known(val media: List<RemoteMediaRef>, val arriving: Boolean)

    private val known = MutableStateFlow(Known(media, arriving))
    private val mutableVersion = MutableStateFlow(0)

    /** Changes when there may be more. */
    val version: StateFlow<Int> = mutableVersion.asStateFlow()

    /** The list that was given last. */
    val media: List<RemoteMediaRef>
        get() = known.value.media

    /** More of the folder is on its way. */
    val arriving: Boolean
        get() = known.value.arriving

    /** All of it was tried. What comes after that needs another one. */
    @Volatile var finished = false

    private var using: List<RemoteMediaRef>? = null
    private var places: Map<RemoteMediaRef, Int>? = null
    private var asked = BitSet()
    private var taken = 0
    private var told = 0
    private var rest: Iterator<Int> = emptyList<Int>().iterator()
    private var seen: RemoteInView? = null
    private var first = -1
    private var last = -1
    private var down = true
    private var turn = 0

    /** The same folder with more in it, or in its order. */
    fun replace(media: List<RemoteMediaRef>, arriving: Boolean) {
        known.value = Known(media, arriving)
        mutableVersion.value++
    }

    /** Everything again: what was halfway when it was stopped is not lost. */
    @Synchronized
    fun again() {
        using = null
        asked = BitSet()
        taken = 0
        told = 0
        finished = false
    }

    /** How many more there are to do than the last time it was asked. */
    @Synchronized
    fun more(): Int {
        update()
        val total = minOf(room, if (places == null) RemoteLoadAhead.endsFirst(using!!.size, room).sumOf(IntRange::count) else using!!.size)
        return (total - told).coerceAtLeast(0).also { told += it }
    }

    /** With what is in [view] in front of the person. Null when there is nothing left for now. */
    @Synchronized
    fun next(view: RemoteInView?): RemoteMediaRef? {
        update()
        if (taken >= room) return null
        if (view !== seen) look(view)
        val place = around() ?: rest()
        if (place == null) return null
        asked.set(place)
        taken++
        return using!![place]
    }

    private fun update() {
        val media = known.value.media
        if (media === using) return
        val before = using
        val old = asked
        // Of one that is too large to be saved whole there is no map: only its start is saved.
        val now = if (media.size > RemoteBrowser.MaxItems) null else HashMap<RemoteMediaRef, Int>(media.size * 2).also { media.forEachIndexed { at, ref -> it[ref] = at } }
        asked = BitSet(media.size)
        if (before != null) {
            var at = old.nextSetBit(0)
            while (at >= 0) {
                val ref = before[at]
                (if (now != null) now[ref] else at.takeIf { it < media.size && media[it] == ref })?.let(asked::set)
                at = old.nextSetBit(at + 1)
            }
        }
        using = media
        places = now
        rest = RemoteLoadAhead.endsFirst(media.size).asSequence().flatten().iterator()
        seen = null
        first = -1
    }

    private fun look(view: RemoteInView?) {
        seen = view
        val map = places ?: return
        val on = view?.visible.orEmpty().mapNotNull { map[it] }
        // Something else is on screen: what is around the last place is still the best there is.
        if (on.isEmpty()) return
        val start = on.min()
        if (first >= 0 && start != first) down = start > first
        first = start
        last = on.max()
    }

    private fun around(): Int? {
        if (first < 0) return null
        val below = asked.nextClearBit(first).takeIf { it < minOf(using!!.size, last + 1 + Around) }
        val above = asked.previousClearBit(first - 1).takeIf { it >= maxOf(0, first - Around) }
        // What is on screen before anything else.
        if (below != null && below <= last) return below
        val ahead = turn++ % 4 < 3
        return if (ahead == down) below ?: above else above ?: below
    }

    private fun rest(): Int? {
        while (rest.hasNext()) rest.next().let { if (!asked.get(it)) return it }
        return null
    }

    private companion object {
        /** How far from the screen it goes before the ends of the folder. */
        const val Around = 1_000
    }
}
