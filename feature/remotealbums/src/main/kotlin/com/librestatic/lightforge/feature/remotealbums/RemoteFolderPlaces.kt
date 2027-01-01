package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.IntSize
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.TimelineDensityState
import com.librestatic.lightforge.feature.photos.newTimelineDensityState

/**
 * Where a grid was left. The state of a grid keeps everything it showed last, with its pictures and the whole list
 * behind them, so there is only one while the grid is on screen: after some large folders, the ones kept would fill
 * the memory.
 */
class GridPlace {
    private var index = 0
    private var offset = 0

    /** The first item in sight: what is before it can be different, or not here yet, when the person comes back. */
    internal var key: String? = null
        private set

    internal fun open() = LazyGridState(index, offset)

    /** To begin with the item where it was left, which is now at [index]. */
    internal fun returnTo(density: TimelineDensityState, index: Int) = density.beginAt(index, -offset)

    internal fun leave(grid: LazyGridState) {
        val first = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == grid.firstVisibleItemIndex }
        // Drawn with nothing in it, which takes it to its start: the place is still the one before.
        if (first == null && grid.layoutInfo.viewportSize != IntSize.Zero) return
        if (first != null) key = (first.key as? String)?.takeIf { grid.canScrollBackward }
        index = grid.firstVisibleItemIndex
        offset = grid.firstVisibleItemScrollOffset
    }

    @Composable
    fun rememberState(): LazyGridState {
        val grid = remember(this) { open() }
        DisposableEffect(this, grid) { onDispose { leave(grid) } }
        return grid
    }
}

/** How each folder was left, so that coming back from a photo, a subfolder or "All files" finds it the same. */
class RemoteFolderPlaces {
    class Place {
        val grid = GridPlace()
        val density = newTimelineDensityState()
        val allFolders = mutableStateOf(false)
        val notice = RemoteSearchNoticeState()
    }

    private val places = mutableMapOf<RemoteScreen.Folder, Place>()

    /** The list of folders beside the photos, the same one for all of them. */
    var list = LazyListState()
        private set

    private val notices = mutableMapOf<RemoteScreen, RemoteSearchNoticeState>()

    /** How the notice of the search was left in "All files". */
    fun notice(screen: RemoteScreen) = notices.getOrPut(screen) { RemoteSearchNoticeState() }

    /** How "All folders" of an album was left, also after opening one of them. */
    class FoldersPlace {
        val grid = GridPlace()
        val density = newTimelineDensityState()
        val notice = RemoteSearchNoticeState()
    }

    private val all = mutableMapOf<Pair<String, RemotePath>, FoldersPlace>()

    operator fun get(screen: RemoteScreen.AllFolders): FoldersPlace = all.getOrPut(screen.connectionId to screen.root) { FoldersPlace() }

    operator fun get(folder: RemoteScreen.Folder): Place = places.getOrPut(folder) { Place() }

    fun forget() {
        places.clear()
        all.clear()
        list = LazyListState()
        notices.clear()
    }
}
