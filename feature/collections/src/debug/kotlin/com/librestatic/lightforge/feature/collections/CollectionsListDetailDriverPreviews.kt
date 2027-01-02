package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.SelectionSpec
import com.librestatic.lightforge.core.thumbnail.fakeThumbnailLoader
import com.librestatic.lightforge.feature.album.AlbumContent
import kotlinx.coroutines.flow.flowOf

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the
// real list-detail layout, the Collections home and the album grid. Render them at 1280x800
// (--qualifiers w1280dp-h800dp); the shell's rail is not part of these previews, so the list pane
// width is the one the app uses for a 1280 dp window (30 percent of it, within 360..420 dp).

private val previewListWidth = 384.dp

/** Collections list with an album open in the detail pane. */
@Preview(widthDp = 1280, heightDp = 800)
@Composable
fun CollectionsListDetailPreview() = ListDetailFixture(openAlbum = true)

/** Collections list with nothing selected: the detail pane shows its placeholder. */
@Preview(widthDp = 1280, heightDp = 800)
@Composable
fun CollectionsListDetailPlaceholderPreview() = ListDetailFixture(openAlbum = false)

/** Change panes in place to check that a scrolled list keeps its position. */
@Preview(widthDp = 1280, heightDp = 800)
@Composable
fun CollectionsPaneSwitchPreview() {
    var wide by remember { mutableStateOf(true) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Button(onClick = { wide = !wide }, modifier = Modifier.testTag("switch-panes")) {
                    Text(if (wide) "Show list only" else "Show both panes")
                }
                CollectionsListDetailLayout(
                    listWidth = previewListWidth.takeIf { wide },
                    list = { CollectionsHomeFixture(albums = 9, folders = 9, memories = 8) },
                    detail = { AlbumDetailFixture() },
                )
            }
        }
    }
}

@Composable
private fun ListDetailFixture(openAlbum: Boolean) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            CollectionsListDetailLayout(
                listWidth = previewListWidth,
                list = { CollectionsHomeFixture(albums = 9, folders = 9, memories = 4) },
                detail = if (openAlbum) ({ AlbumDetailFixture() }) else null,
            )
        }
    }
}

@Composable
private fun AlbumDetailFixture() {
    val album = remember {
        AlbumSummary(AlbumKey.Virtual(1), "Summer 2026", 146, null, MediaKey("external_primary", 100), AlbumAvailability.Available)
    }
    val media = remember { List(album.itemCount.toInt()) { previewMedia(it) } }
    val items = remember { flowOf(PagingData.from(media)) }.collectAsLazyPagingItems()
    val loader = remember { fakeThumbnailLoader() }
    DisposableEffect(loader) { onDispose { loader.close() } }
    var filter by remember { mutableStateOf(AlbumMediaFilter.All) }
    var sort by remember { mutableStateOf(AlbumSort.NewestFirst) }
    CollectionsAlbumDetailPane(
        title = album.name.orEmpty(),
        subtitle = pluralStringResource(
            com.librestatic.lightforge.feature.album.R.plurals.album_item_count, album.itemCount.toInt(), album.itemCount,
        ),
    ) {
        AlbumContent(
            album = album,
            items = items,
            thumbnails = loader,
            filter = filter,
            sort = sort,
            selection = SelectionSpec.explicit(),
            selectionQueryCount = album.itemCount,
            onFilterChange = { filter = it },
            onSortChange = { sort = it },
            onMediaClick = {},
            onMediaSelectionChange = { _, _ -> },
            showHeader = false,
            modifier = Modifier.fillMaxSize(),
            onRenameAlbum = {},
            onDeleteAlbum = {},
            deleteAlbumLabel = "Delete album",
            onSetCover = {},
        )
    }
}

private fun previewMedia(index: Int) = TimelineMedia(
    key = MediaKey("external_primary", 200L + index),
    kind = if (index % 5 == 2) MediaKind.Video else MediaKind.Image,
    generationModified = 1,
    timelineSortMillis = 1_780_000_000_000L - index * 3_600_000L,
    width = 4000,
    height = 3000,
    durationMillis = if (index % 5 == 2) 75_000L else 0L,
    isFavorite = index == 4,
    displayName = "IMG_$index.jpg",
)
