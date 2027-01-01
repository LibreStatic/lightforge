package com.librestatic.lightforge.feature.album

import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.feature.photos.GridDates
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import java.time.Instant
import java.time.ZoneId
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.SelectionSpec
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import kotlinx.coroutines.flow.flowOf

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake albums into the
// real AlbumWithSidePanel and AlbumContent; the top app bar stands in for the one the shell draws.
// Thumbnails are flat tinted bitmaps.

/** A user album with 18 items, albums panel closed. */
@Composable
fun AlbumPreview() = AlbumFrame(albums[0], panelOpen = false)

/** A folder with audio too: its chip next to the others. */
@Composable
fun AlbumAudioPreview() = AlbumFrame(folders[0], panelOpen = false, itemCount = 18, withAudio = true)

/** The same album with the names shown: short and long names, and every tile of a row equally tall. */
@Composable
fun AlbumDetailsPreview() = CompositionLocalProvider(
    LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = true),
) { AlbumFrame(albums[0], panelOpen = false) }

/** A user album with the albums panel open: only user albums are listed. */
@Composable
fun AlbumPanelPreview() = AlbumFrame(albums[0], panelOpen = true, windowClass = GalleryWindowClass.Expanded)

/** A device folder with the panel open: only folders are listed, and there is no overflow menu. */
@Composable
fun AlbumFolderPreview() = AlbumFrame(folders[0], panelOpen = true, windowClass = GalleryWindowClass.Expanded)

/** The albums panel with damaged covers; "Recipes" has no cover and keeps its icon. */
@Composable
fun AlbumPanelBrokenPreview() = AlbumFrame(albums[0], panelOpen = true, windowClass = GalleryWindowClass.Expanded, broken = true)

/** The header of a wide window: a damaged cover, and an album without one. */
@Composable
fun AlbumHeaderBrokenPreview() = LightforgeTheme {
    Surface {
        val loader = remember { brokenThumbnailLoader() }
        Column { WideAlbumHeader(albums[0], loader); WideAlbumHeader(albums[2], loader) }
    }
}

private fun brokenThumbnailLoader() = com.librestatic.lightforge.core.thumbnail.ThumbnailLoader(
    { _, _ -> throw java.io.IOException("damaged") }, maxCacheBytes = 1L * 1024 * 1024, threadCount = 1,
)

/** An album of the length where the handle has to be there. */
@Composable
fun AlbumDatesPreview() = AlbumFrame(albums[1], panelOpen = false, itemCount = 117)

/** An empty user album. */
@Composable
fun AlbumEmptyPreview() = AlbumFrame(albums[2], panelOpen = false, itemCount = 0)

/** A large folder still being read: still places where its photos will be. */
@Composable
fun AlbumLoadingPreview() = CompositionLocalProvider(
    LocalThumbnailTileSettings provides ThumbnailTileSettings(preferredColumns = 8),
) { AlbumFrame(folders[0].copy(itemCount = 626), panelOpen = false, itemCount = 0, loading = true) }

/** A folder of five still being read. */
@Composable
fun AlbumLoadingFewPreview() = CompositionLocalProvider(
    LocalThumbnailTileSettings provides ThumbnailTileSettings(preferredColumns = 8),
) { AlbumFrame(folders[0].copy(itemCount = 5), panelOpen = false, itemCount = 0, loading = true) }

@Composable
private fun AlbumFrame(
    album: AlbumSummary,
    panelOpen: Boolean,
    windowClass: GalleryWindowClass = GalleryWindowClass.Compact,
    itemCount: Int = album.itemCount.toInt(),
    broken: Boolean = false,
    withAudio: Boolean = false,
    loading: Boolean = false,
) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            val media = remember(album, itemCount) { List(itemCount) { media(it) } }
            val items = remember(media) { flowOf(PagingData.from(media)) }.collectAsLazyPagingItems()
            val virtual = remember { flowOf(PagingData.from(albums)) }.collectAsLazyPagingItems()
            val physical = remember { flowOf(PagingData.from(folders)) }.collectAsLazyPagingItems()
            val loader = remember { if (broken) brokenThumbnailLoader() else fakeThumbnailLoader() }
            var open by remember { mutableStateOf(panelOpen) }
            var filter by remember { mutableStateOf(AlbumMediaFilter.All) }
            var sort by remember { mutableStateOf(AlbumSort.NewestFirst) }
            var grouping by remember { mutableStateOf(PhotosGrouping.Day) }
            val days = remember(media) { timelineDays(media) }
            var audioOpen by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxSize()) {
                GalleryTopAppBar(
                    title = album.name.orEmpty(),
                    subtitle = pluralStringResource(R.plurals.album_item_count, itemCount, itemCount),
                    onBack = {},
                    navigationContentDescription = "Back",
                )
                AlbumWithSidePanel(
                    selectedKey = album.key,
                    virtualAlbums = virtual,
                    physicalAlbums = physical,
                    thumbnails = loader,
                    windowClass = windowClass,
                    open = open,
                    onOpenChange = { open = it },
                    onAlbumSelect = {},
                    modifier = Modifier.weight(1f),
                ) { contentModifier ->
                    AlbumContent(
                        album = album,
                        items = items,
                        thumbnails = loader,
                        filter = filter,
                        sort = sort,
                        selection = SelectionSpec.explicit(),
                        selectionQueryCount = itemCount.toLong(),
                        onFilterChange = { filter = it },
                        onSortChange = { sort = it },
                        onMediaClick = {},
                        onMediaSelectionChange = { _, _ -> },
                        showHeader = false,
                        loading = loading,
                        modifier = contentModifier,
                        onRenameAlbum = {},
                        onDeleteAlbum = {},
                        deleteAlbumLabel = "Delete album",
                        onSetCover = {},
                        audio = if (!withAudio) null else AlbumAudio(audioOpen, { audioOpen = it }) { header -> header(16.dp) },
                        dates = GridDates(if (sort == AlbumSort.NewestFirst) days else emptyList(), grouping, { grouping = it }) { places -> media.slice(places) },
                    )
                }
            }
        }
    }
}

private val albums = listOf(
    AlbumSummary(AlbumKey.Virtual(1), "Patagonia", 18, null, MediaKey("external_primary", 100), AlbumAvailability.Available),
    AlbumSummary(AlbumKey.Virtual(2), "Birthday", 42, null, MediaKey("external_primary", 101), AlbumAvailability.Available),
    AlbumSummary(AlbumKey.Virtual(3), "Recipes", 0, null, null, AlbumAvailability.Available),
)

private val folders = listOf(
    AlbumSummary(AlbumKey.Physical("external_primary", 10), "Camera", 1240, null, MediaKey("external_primary", 102), AlbumAvailability.Available),
    AlbumSummary(AlbumKey.Physical("external_primary", 11), "Screenshots", 96, null, MediaKey("external_primary", 103), AlbumAvailability.Available),
    AlbumSummary(AlbumKey.Physical("external_primary", 12), "WhatsApp Images", 530, null, MediaKey("external_primary", 104), AlbumAvailability.Available),
)

private fun media(index: Int) = TimelineMedia(
    key = MediaKey("external_primary", 200L + index),
    kind = if (index % 5 == 2) MediaKind.Video else MediaKind.Image,
    generationModified = 1,
    timelineSortMillis = 1_780_000_000_000L - index * 3_600_000L,
    width = 4000,
    height = 3000,
    durationMillis = if (index % 5 == 2) 75_000L else 0L,
    isFavorite = index == 4,
    displayName = if (index % 3 == 1) "Family trip to the lakes, last afternoon before the rain $index.jpg" else "IMG_$index.jpg",
)

private fun timelineDays(media: List<TimelineMedia>): List<TimelineDayBucket> =
    media.groupingBy { Instant.ofEpochMilli(it.timelineSortMillis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() }
        .eachCount().map { (day, count) -> TimelineDayBucket(day, count) }
