package com.librestatic.lightforge.feature.album

import com.librestatic.lightforge.feature.photos.hasEveryPlace
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.feature.photos.GridScrollLabels
import com.librestatic.lightforge.feature.photos.rememberGridScrollLabels

/** What the handle of the album says of [media], by the order it is in; null for a shuffle, which has none. */
internal fun AlbumSort.scrollLabel(media: TimelineMedia, labels: GridScrollLabels): String? =
    when (order) {
        MediaOrder.DateTaken -> labels.date(media.timelineSortMillis)
        MediaOrder.DateModified -> labels.date(media.dateModifiedSeconds * 1_000)
        MediaOrder.Name, MediaOrder.NameExact -> media.displayName?.let(labels::name)
        MediaOrder.Path -> media.relativePath?.trimEnd('/')?.substringAfterLast('/')
        MediaOrder.Size -> labels.size(media.sizeBytes)
        MediaOrder.Random -> null
    }

/** For the handle of a grid with [items]; null while they are not all placed, which leaves the grid without it. */
@Composable
internal fun rememberAlbumScrollLabel(items: LazyPagingItems<TimelineMedia>, sort: AlbumSort): ((Int) -> String?)? {
    val labels = rememberGridScrollLabels()
    val order by rememberUpdatedState(sort)
    val label = remember(items, labels) {
        { tile: Int -> if (tile in 0 until items.itemCount) items.peek(tile)?.let { order.scrollLabel(it, labels) } else null }
    }
    return label.takeIf { items.hasEveryPlace() }
}
