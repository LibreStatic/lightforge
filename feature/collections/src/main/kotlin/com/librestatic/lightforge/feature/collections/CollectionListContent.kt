package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/** Every virtual album as an adaptive grid, opened from the "See all" action of the Collections home. */
@Composable
fun AllAlbumsContent(
    albums: LazyPagingItems<AlbumSummary>,
    thumbnailLoader: ThumbnailLoader?,
    onAlbumClick: (AlbumSummary) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Folder tiles first, selection and the open folder page; [albums] should then exclude grouped albums. */
    albumFolders: AlbumFolderSection? = null,
) {
    albumFolders?.page?.let { page -> page(); return }
    val folders = albumFolders?.folders.orEmpty()
    Column(modifier.fillMaxSize()) {
        if (albumFolders?.actions?.selection?.active == true) {
            AlbumFolderSelectionBar(albumFolders.actions.selection.count, albumFolders.onClearSelection, albumFolders.onMoveSelection)
        } else GalleryTopAppBar(
            title = stringResource(R.string.collections_albums_all_title),
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.collections_albums_all_back),
            actions = { albumFolders?.let { AlbumSectionOverflow(it.onNewFolder) } },
        )
        if (albums.itemCount + folders.size == 0 && albums.loadState.refresh !is LoadState.Loading) {
            GalleryEmptyState(
                title = stringResource(R.string.collections_empty),
                body = stringResource(R.string.collections_empty_body),
                icon = GalleryIcons.PhotoLibrary,
                modifier = Modifier.weight(1f).fillMaxSize().padding(bottom = galleryBottomContentPadding(GallerySpacing.Lg)),
            )
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val gap = 8.dp
            LazyVerticalGrid(
                columns = GridCells.Fixed(collectionGridColumns(maxWidth - GallerySpacing.Lg * 2)),
                modifier = Modifier.fillMaxSize().widthIn(max = 1_200.dp),
                contentPadding = PaddingValues(
                    start = GallerySpacing.Lg, end = GallerySpacing.Lg, top = gap,
                    bottom = galleryBottomContentPadding(GallerySpacing.Lg),
                ),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                if (albumFolders != null) items(folders, key = { "folder:${it.id}" }) { folder ->
                    CollectionTile(folder.asCollectionCard(albumFolders.actions), thumbnailLoader)
                }
                items(albums.itemCount, key = { index -> albums.peek(index)?.let { "album:${it.key}" } ?: "placeholder:$index" }) { index ->
                    albums[index]?.asCollectionCard(onAlbumClick, albumFolders?.actions)?.let { CollectionTile(it, thumbnailLoader) }
                }
            }
        }
    }
    albumFolders?.dialogs?.invoke()
}
