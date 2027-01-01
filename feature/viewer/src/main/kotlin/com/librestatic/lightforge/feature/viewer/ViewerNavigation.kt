package com.librestatic.lightforge.feature.viewer

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.selection.MediaQuery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ViewerPosition(
    val sourceQuery: MediaQuery,
    val current: MediaKey,
)

data class ViewerUiState(
    val items: List<TimelineMedia> = emptyList(),
    val currentIndex: Int = -1,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val isLoading: Boolean = false,
    /** The stacks among [items]. Their photos sit next to each other, in the stack's own order. */
    val stacks: List<ViewerStack> = emptyList(),
) {
    val current: TimelineMedia? get() = items.getOrNull(currentIndex)

    /** Without the items that just left the library. The shown one stays until the viewer moves on. */
    fun withoutHidden(hidden: Set<MediaKey>): ViewerUiState {
        val shown = current?.key
        val gone = if (shown == null) hidden else hidden - shown
        if (items.none { it.key in gone }) return this
        val left = items.filterNot { it.key in gone }
        return copy(
            items = left,
            currentIndex = left.indexOfFirst { it.key == shown },
            stacks = stacks.mapNotNull { it.without(gone) },
        )
    }
}

/**
 * What the viewer shows once [removed] leaves it: the next photo of its [stack], or the previous one at the
 * end of it, and outside a stack the next item of the library, or the previous one.
 */
fun viewerNeighbourAfterRemoval(
    items: List<TimelineMedia>,
    stack: ViewerStack?,
    removed: MediaKey,
): TimelineMedia? {
    fun around(list: List<TimelineMedia>): TimelineMedia? {
        val index = list.indexOfFirst { it.key == removed }
        return if (index < 0) null else list.getOrNull(index + 1) ?: list.getOrNull(index - 1)
    }
    return stack?.let { around(it.photos) } ?: around(items)
}

enum class NeighborDirection { Previous, Next }

fun interface ViewerNeighborSource {
    suspend fun neighbor(
        sourceQuery: MediaQuery,
        current: MediaKey,
        direction: NeighborDirection,
    ): MediaKey?
}

/** Navigation always resolves against the query captured when the viewer was opened. */
class ViewerNavigationController(
    sourceQuery: MediaQuery,
    anchor: MediaKey,
    private val neighbors: ViewerNeighborSource,
) {
    private val mutex = Mutex()
    private val mutablePosition = MutableStateFlow(ViewerPosition(sourceQuery, anchor))
    val position: StateFlow<ViewerPosition> = mutablePosition

    suspend fun move(direction: NeighborDirection): Boolean = mutex.withLock {
        val current = mutablePosition.value
        val neighbor = neighbors.neighbor(current.sourceQuery, current.current, direction)
            ?: return false
        mutablePosition.value = current.copy(current = neighbor)
        true
    }
}
