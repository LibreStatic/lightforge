package com.librestatic.lightforge.feature.audioplayer

/**
 * One audio file that can be played, on the device or on a server. [id] identifies it in the queue and
 * [uri] is what the player opens (a content address in both cases).
 */
data class AudioTrack(
    val id: String,
    val uri: String,
    val title: String,
    /** Artist, album or folder; whatever is known. */
    val subtitle: String? = null,
    val durationMillis: Long? = null,
)

/** What plays and what comes before and after it. Never empty: without anything to play there is no queue. */
data class AudioQueue(val tracks: List<AudioTrack>, val index: Int) {
    init {
        require(index in tracks.indices)
        require(tracks.distinctBy { it.id }.size == tracks.size) { "A file is in the queue once" }
    }

    val current: AudioTrack get() = tracks[index]
    val hasNext: Boolean get() = index < tracks.lastIndex
    val hasPrevious: Boolean get() = index > 0

    /** The queue one file further, or null at the end: playback stops there, it does not start over. */
    fun next(): AudioQueue? = if (hasNext) copy(index = index + 1) else null

    /**
     * What "previous" does [positionMillis] into the file: back to its start once it has been playing for a
     * moment (the same queue), otherwise to the file before. The first file always starts over.
     */
    fun previous(positionMillis: Long): AudioQueue =
        if (hasPrevious && positionMillis <= RestartAfterMillis) copy(index = index - 1) else this

    /** Takes out files that were deleted or are no longer available. */
    fun without(ids: Set<String>): AudioQueueRemoval {
        if (tracks.none { it.id in ids }) return AudioQueueRemoval.Unaffected(this)
        val left = tracks.filterNot { it.id in ids }
        val before = tracks.take(index).count { it.id !in ids }
        return when {
            current.id !in ids -> AudioQueueRemoval.Unaffected(AudioQueue(left, before))
            // The first one left after the file that played takes its place.
            before < left.size -> AudioQueueRemoval.Moved(AudioQueue(left, before))
            else -> AudioQueueRemoval.Ended
        }
    }

    companion object {
        /** The part of [folder] that fits in a queue that starts at [index]; empty when there is no such file. */
        fun <T> around(folder: List<T>, index: Int): List<T> {
            if (index !in folder.indices) return emptyList()
            val from = minOf(index - MostBefore, folder.size - MostTracks).coerceAtLeast(0)
            return folder.subList(from, minOf(from + MostTracks, folder.size))
        }

        /** Media players agree on about three seconds. */
        const val RestartAfterMillis = 3_000L

        /** A folder can have a hundred thousand files, and every one in the queue takes memory and time to start. */
        const val MostTracks = 1_000

        /** How many of [MostTracks] come before the one that was tapped. */
        private const val MostBefore = 100

        /**
         * The queue for a tap on [tapped]: its [folder] in the order shown, starting at the file, or only
         * that file when [queueFolder] is off. Of a very large folder, the ones around the file. A file that is not in [folder] (it changed meanwhile) plays alone.
         */
        fun forTap(tapped: AudioTrack, folder: List<AudioTrack>, queueFolder: Boolean): AudioQueue {
            val at = if (queueFolder) folder.indexOfFirst { it.id == tapped.id } else -1
            if (at < 0) return AudioQueue(listOf(tapped), 0)
            val tracks = around(folder, at).distinctBy { it.id }
            return AudioQueue(tracks, tracks.indexOfFirst { it.id == tapped.id })
        }
    }
}

sealed interface AudioQueueRemoval {
    /** What plays goes on without a break. */
    data class Unaffected(val queue: AudioQueue) : AudioQueueRemoval

    /** What played is gone and the file after it plays from its start (or waits, if playback was paused). */
    data class Moved(val queue: AudioQueue) : AudioQueueRemoval

    /** What played is gone and nothing follows it: playback stops and the player closes. */
    data object Ended : AudioQueueRemoval
}
