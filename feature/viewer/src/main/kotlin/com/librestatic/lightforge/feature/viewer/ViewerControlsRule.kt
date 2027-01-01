package com.librestatic.lightforge.feature.viewer

/**
 * When a video brings the controls back by itself. Hidden ones stay hidden from one file to the next, so it is only when
 * the video that was playing on screen stops, because it ended or the person paused it. One that is still loading does not.
 */
internal class ViewerControlsRule {
    private var played: Any? = null

    /** What the video [id] on screen does now. True when the controls have to be seen. */
    fun shows(id: Any, ready: Boolean, playing: Boolean): Boolean {
        if (played != id) played = null
        if (!ready) return false
        if (playing) {
            played = id
            return false
        }
        val stopped = played != null
        played = null
        return stopped
    }
}
