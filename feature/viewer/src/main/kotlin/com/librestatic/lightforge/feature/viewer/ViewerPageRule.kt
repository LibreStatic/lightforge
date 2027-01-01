package com.librestatic.lightforge.feature.viewer

/**
 * Who leads when the pages and the chosen item differ. A choice that the pages reported themselves never moves them:
 * its answer can come late, when the person is already further on. Only a choice from somewhere else does.
 */
internal class ViewerPageRule(private var selected: Any) {
    /** What was asked for and has not been answered yet, oldest first. */
    private val asked = ArrayDeque<Any>()
    private var wanted = selected

    /** The pages came to rest on [id]. True when the app has to be told. */
    fun settled(id: Any): Boolean {
        if (id == wanted) return false
        wanted = id
        asked.remove(id)
        asked.addLast(id)
        return true
    }

    /** Picked from a strip, not by paging: its answer does move the pages. */
    fun chosen(id: Any) {
        asked.remove(id)
        wanted = id
    }

    /**
     * The app now has [id] as the chosen one, or its list changed. [shown] is what the pages show, null before there
     * is anything, and [shownIsListed] whether it still exists. True when the pages have to go to [id].
     */
    fun moves(id: Any, shown: Any?, shownIsListed: Boolean): Boolean {
        val changed = id != selected
        selected = id
        if (shown == null || !shownIsListed) return lead(id)
        val answer = id in asked
        if (answer) while (asked.removeFirst() != id) Unit
        if (id == shown) return false
        return if (changed && !answer) lead(id) else false
    }

    private fun lead(id: Any): Boolean {
        asked.clear()
        wanted = id
        return true
    }
}
