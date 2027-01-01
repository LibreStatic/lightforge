package com.librestatic.lightforge.feature.photos

import com.librestatic.lightforge.core.designsystem.clearOfNavigationPanel
import com.librestatic.lightforge.core.designsystem.fadingHorizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryHeights
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuIcons
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * The Photos filter row: what to show (multi-select chips), how it is ordered (a sort menu) and, on wide
 * windows, how many items the current view holds. Compact windows scroll the chips and keep the
 * sort button pinned at the end; wide windows put everything on one line.
 */
@Composable
fun PhotosFilterBar(
    filters: Set<PhotosFilter>,
    onFilterToggle: (PhotosFilter) -> Unit,
    sort: PhotosSort,
    onSortChange: ((PhotosSort) -> Unit)?,
    totalCount: Int?,
    wide: Boolean,
    modifier: Modifier = Modifier,
    /** The chips that make sense here, in this order. */
    available: List<PhotosFilter> = PictureFilters,
    /** The orders that this list can be put in. */
    offeredSorts: List<PhotosSort> = PhotosSort.entries,
) {
    // The chips may not fit: the chosen one must be in sight, also after coming back, or the list would seem incomplete.
    val first = available.firstOrNull { it in filters }
    val chosen = remember { BringIntoViewRequester() }
    // A chip grows when it gets its check mark: asked for before that, only the old width would be brought in sight.
    var chosenSize by remember { mutableStateOf(IntSize.Zero) }
    val fade = with(LocalDensity.current) { 32.dp.toPx() }
    LaunchedEffect(first, chosenSize) {
        if (first == null) return@LaunchedEffect
        // Before the first frame nothing has a place yet, and the request would be lost.
        withFrameNanos {}
        // Clear of the faded edge too, which would make it look cut.
        chosen.bringIntoView(Rect(-fade, 0f, chosenSize.width + fade, chosenSize.height.toFloat()))
    }
    Row(
        modifier
            .fillMaxWidth()
            .clearOfNavigationPanel()
            .heightIn(min = GalleryHeights.TouchTarget)
            .testTag("photos_filter_bar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (wide && totalCount != null) {
            Text(
                pluralStringResource(R.plurals.library_summary, totalCount, totalCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(end = GallerySpacing.Lg),
            )
        }
        // The chips get what the order leaves, and scroll in it; with the count they stay by the order.
        Box(
            Modifier.weight(1f),
            contentAlignment = if (wide && totalCount != null) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Row(
                Modifier.fadingHorizontalScroll(),
                horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                available.forEach { option ->
                    // All is the empty selection; every other chip adds or removes its kind.
                    val selected = if (option == PhotosFilter.All) filters.isEmpty() else option in filters
                    FilterChip(
                        selected = selected,
                        onClick = { onFilterToggle(option) },
                        label = { Text(stringResource(option.labelRes), maxLines = 1) },
                        leadingIcon = if (selected) {
                            { Icon(GalleryIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else null,
                        modifier = Modifier.testTag("photos_filter_${option.name.lowercase()}")
                            .then(
                                if (option == first) Modifier.bringIntoViewRequester(chosen).onSizeChanged { chosenSize = it } else Modifier,
                            ),
                    )
                }
            }
        }
        if (onSortChange != null) {
            Spacer(Modifier.width(GallerySpacing.Xs))
            SortMenu(sort, onSortChange, offeredSorts, showLabel = wide)
        }
    }
}

@Composable
private fun SortMenu(sort: PhotosSort, onSortChange: (PhotosSort) -> Unit, offered: List<PhotosSort>, showLabel: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val current = stringResource(sort.labelRes)
    val description = stringResource(R.string.photos_sort_current, current)
    Box {
        if (showLabel) {
            TextButton(
                onClick = { expanded = true },
                modifier = Modifier.semantics { contentDescription = description }.testTag("photos_sort"),
            ) {
                Icon(GalleryIcons.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(GallerySpacing.Sm))
                Text(current, maxLines = 1)
                Icon(GalleryIcons.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        } else {
            GalleryExpressiveIconButton(onClick = { expanded = true }, modifier = Modifier.testTag("photos_sort")) {
                Icon(GalleryIcons.Sort, contentDescription = description)
            }
        }
        GalleryDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            offered.forEach { option ->
                GalleryMenuItem(
                    text = stringResource(option.labelRes),
                    icon = option.icon,
                    checked = option == sort,
                    radio = true,
                    onClick = {
                        expanded = false
                        onSortChange(option)
                    },
                    testTag = "photos_sort_${option.name.lowercase()}",
                )
            }
        }
    }
}

private val PhotosFilter.labelRes: Int
    get() = when (this) {
        PhotosFilter.All -> R.string.photos_filter_all
        PhotosFilter.Photos -> R.string.photos_filter_photos
        PhotosFilter.Videos -> R.string.photos_filter_videos
        PhotosFilter.Animated -> R.string.photos_filter_animated
        PhotosFilter.Raw -> R.string.photos_filter_raw
        PhotosFilter.Audio -> R.string.photos_filter_audio
    }

internal val PhotosSort.icon: ImageVector
    get() = when (this) {
        PhotosSort.Newest -> GalleryMenuIcons.SortNewest
        PhotosSort.Oldest -> GalleryMenuIcons.SortOldest
        PhotosSort.RecentlyModified -> GalleryMenuIcons.SortRecentlyModified
        PhotosSort.LeastRecentlyModified -> GalleryMenuIcons.SortRecentlyModified
        PhotosSort.Name, PhotosSort.NameDescending, PhotosSort.NameExact, PhotosSort.NameExactDescending -> GalleryMenuIcons.SortName
        PhotosSort.Folder, PhotosSort.FolderDescending -> GalleryIcons.Folder
        PhotosSort.Largest, PhotosSort.Smallest -> GalleryMenuIcons.SortLargest
        PhotosSort.Random -> GalleryMenuIcons.SortRandom
    }

internal val PhotosSort.labelRes: Int
    get() = when (this) {
        PhotosSort.Newest -> R.string.photos_sort_newest
        PhotosSort.Oldest -> R.string.photos_sort_oldest
        PhotosSort.RecentlyModified -> R.string.photos_sort_modified
        PhotosSort.LeastRecentlyModified -> R.string.photos_sort_modified_oldest
        PhotosSort.Name -> R.string.photos_sort_name
        PhotosSort.NameDescending -> R.string.photos_sort_name_desc
        PhotosSort.NameExact -> R.string.photos_sort_name_exact_asc
        PhotosSort.NameExactDescending -> R.string.photos_sort_name_exact_desc
        PhotosSort.Folder -> R.string.photos_sort_folder_asc
        PhotosSort.FolderDescending -> R.string.photos_sort_folder_desc
        PhotosSort.Largest -> R.string.photos_sort_largest
        PhotosSort.Smallest -> R.string.photos_sort_smallest
        PhotosSort.Random -> R.string.photos_sort_random
    }
