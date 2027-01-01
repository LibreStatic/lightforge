package com.librestatic.lightforge.feature.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CastItem(
    val id: String,
    val title: String,
    val kind: CastKind,
    val source: CastSource,
    /** Items flagged private (e.g. from a locked/private folder) are never cast. */
    val isPrivate: Boolean = false,
    val fileName: String? = null,
    val durationMs: Long? = null,
    /** What the TV shows as the item's title (localized, generic); never the file name. Null falls back to a plain word. */
    val tvTitle: String? = null,
    /** Only for an item of a server; it ends with the cast. */
    val permit: ServerCastPermit? = null,
)

data class QueueState(val items: List<CastItem> = emptyList(), val index: Int = 0) {
    val current: CastItem? get() = items.getOrNull(index)
    val hasNext: Boolean get() = index + 1 < items.size
    val hasPrevious: Boolean get() = index > 0
}

/**
 * Ordered list of items to cast with a current index and an optional slideshow timer. The timer runs on
 * [scope], so tests drive it with virtual time.
 */
class CastQueue(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(QueueState())
    val state: StateFlow<QueueState> = _state.asStateFlow()

    private var slideshowJob: Job? = null

    /** Adds [item] unless it is private; returns whether it was accepted. */
    fun add(item: CastItem): Boolean {
        if (item.isPrivate) return false
        _state.value = _state.value.let { it.copy(items = it.items + item) }
        return true
    }

    /** Replaces the queue with the non-private subset of [items]; returns how many were rejected. */
    fun setItems(items: List<CastItem>, startIndex: Int = 0): Int {
        val allowed = items.filter { !it.isPrivate }
        _state.value = QueueState(allowed, startIndex.coerceIn(0, (allowed.size - 1).coerceAtLeast(0)))
        return items.size - allowed.size
    }

    fun next(): Boolean {
        val s = _state.value
        if (!s.hasNext) return false
        _state.value = s.copy(index = s.index + 1)
        return true
    }

    fun previous(): Boolean {
        val s = _state.value
        if (!s.hasPrevious) return false
        _state.value = s.copy(index = s.index - 1)
        return true
    }

    fun clear() {
        stopSlideshow()
        _state.value = QueueState()
    }

    val slideshowRunning: Boolean get() = slideshowJob?.isActive == true

    /** Advances every [intervalMs] until the last item is reached, then stops. */
    fun startSlideshow(intervalMs: Long) {
        require(intervalMs > 0)
        stopSlideshow()
        slideshowJob = scope.launch {
            while (true) {
                delay(intervalMs)
                if (!next()) break
            }
        }
    }

    fun stopSlideshow() {
        slideshowJob?.cancel()
        slideshowJob = null
    }
}
