package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorRow
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorState
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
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
) {
    Column(modifier.fillMaxSize()) {
        GalleryTopAppBar(
            title = stringResource(R.string.collections_albums_all_title),
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.collections_albums_all_back),
        )
        val refresh = albums.loadState.refresh
        if (albums.itemCount == 0 && refresh is LoadState.Loading) {
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                GalleryLoadingIndicator()
            }
        } else if (albums.itemCount == 0 && refresh is LoadState.Error) {
            GalleryLoadErrorState(onRetry = albums::retry, modifier = Modifier.weight(1f).fillMaxSize())
        } else if (albums.itemCount == 0) {
            GalleryEmptyState(
                title = stringResource(R.string.collections_empty),
                body = stringResource(R.string.collections_albums_all_empty_body),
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
                items(albums.itemCount, key = { index -> albums.peek(index)?.let { "album:${it.key}" } ?: "placeholder:$index" }) { index ->
                    albums[index]?.asCollectionCard(onAlbumClick)?.let { CollectionTile(it, thumbnailLoader) }
                }
                if (albums.loadState.append is LoadState.Error) {
                    item(key = "append-error", span = { GridItemSpan(maxLineSpan) }) {
                        GalleryLoadErrorRow(onRetry = albums::retry)
                    }
                }
            }
        }
    }
}
