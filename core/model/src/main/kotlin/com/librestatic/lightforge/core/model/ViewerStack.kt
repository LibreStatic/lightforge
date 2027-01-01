package com.librestatic.lightforge.core.model

/**
 * A stack as the viewer shows it: every photo of it that the current library view allows, in the stack's
 * own order. [main] is the photo that stands for the stack in the grid.
 */
data class ViewerStack(val id: String, val main: MediaKey, val photos: List<TimelineMedia>) {
    init {
        require(photos.size >= 2 && photos.any { it.key == main })
    }

    operator fun contains(key: MediaKey): Boolean = photos.any { it.key == key }

    /** What "keep this one, delete the rest" would move to the trash. Empty when [keep] is not in the stack. */
    fun othersThan(keep: MediaKey): List<TimelineMedia> =
        if (keep in this) photos.filterNot { it.key == keep } else emptyList()

    /** The stack once [keys] are gone; null when what is left is no longer a stack. */
    fun without(keys: Set<MediaKey>): ViewerStack? {
        if (photos.none { it.key in keys }) return this
        val left = photos.filterNot { it.key in keys }
        if (left.size < 2) return null
        // The same rule as the grid: without its main photo, the first one stands for the stack.
        return copy(main = if (main in keys) left.first().key else main, photos = left)
    }

    companion object {
        /** Null for fewer than two photos. A [cover] that is not among them gives way to the first one. */
        fun of(id: String, cover: MediaKey, photos: List<TimelineMedia>): ViewerStack? =
            if (photos.size < 2) null
            else ViewerStack(id, photos.firstOrNull { it.key == cover }?.key ?: photos.first().key, photos)
    }
}

/** The stack [key] belongs to, or null. */
fun List<ViewerStack>.holding(key: MediaKey?): ViewerStack? = key?.let { wanted -> firstOrNull { wanted in it } }
