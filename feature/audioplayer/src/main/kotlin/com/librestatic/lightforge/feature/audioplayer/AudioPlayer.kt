package com.librestatic.lightforge.feature.audioplayer

import kotlinx.coroutines.flow.StateFlow

enum class AudioPlayerStatus {
    /** Opening the file or waiting for more of it. */
    Loading,
    Playing,
    Paused,

    /** The last file of the queue reached its end. */
    Ended,

    /** This file cannot be played. */
    Failed,
}

/** What the player bar shows. */
data class AudioPlayerState(
    val queue: AudioQueue,
    val status: AudioPlayerStatus,
    val positionMillis: Long = 0,
    /** Null until the file says how long it is. */
    val durationMillis: Long? = queue.current.durationMillis,
    /** The cover that comes inside the file, as an encoded image; null while there is none. */
    val artwork: ByteArray? = null,
) {
    val track: AudioTrack get() = queue.current

    /** 0..1, or null while the length is unknown. */
    val progress: Float?
        get() = durationMillis?.takeIf { it > 0 }?.let { (positionMillis.toFloat() / it).coerceIn(0f, 1f) }
}

/**
 * The one audio player of the app, as the screens see it.
 *
 * The playback service implements it, because playback outlives every screen: it goes on when the folder is
 * left and with the screen off, and stops when the app is swiped away. The implementation hands
 * [AudioQueue.tracks] to its player as one playlist, so the notification and headset buttons move through the
 * same queue, and applies [AudioQueue.without] to it when files disappear. Every call is made on the main thread.
 */
interface AudioPlayer {
    /** Null while there is nothing to play; the player bar is hidden then. */
    val state: StateFlow<AudioPlayerState?>

    /** Replaces whatever was playing and starts at the queue's current file. */
    fun play(queue: AudioQueue)

    /** Pauses or goes on; after the end of the queue it plays the last file again. */
    fun togglePlayback()

    fun next()

    fun previous()

    fun seekTo(positionMillis: Long)

    /** Files that were deleted, moved to the trash or can no longer be read, by [AudioTrack.id]. */
    fun remove(ids: Set<String>)

    /** Stops playback and closes the player: [state] becomes null. */
    fun close()
}
