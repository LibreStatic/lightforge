package com.librestatic.lightforge.feature.audioplayer

/**
 * Keeps the audio player and the videos of the app from sounding together: whichever starts last is heard, and the
 * other one is paused. Android does not do it for us, because the viewer never asks for the sound of the device: a
 * silent or autoplaying video must not stop the music of another app. Several videos may sound at once, as when two
 * are compared. Main thread only.
 */
object PlayingSound {
    private val videos = LinkedHashMap<Any, () -> Unit>()
    private var audio: (() -> Unit)? = null

    /** [owner] is a video that is heard from now on; [pause] stops it if the audio player starts. */
    fun videoStarted(owner: Any, pause: () -> Unit) {
        videos[owner] = pause
        audio?.invoke()
    }

    /** It stopped, was muted or is gone. */
    fun videoStopped(owner: Any) {
        videos.remove(owner)
    }

    fun audioStarted(pause: () -> Unit) {
        audio = pause
        // Pausing one takes it out of the list.
        videos.values.toList().forEach { it() }
    }

    fun audioStopped() {
        audio = null
    }
}
