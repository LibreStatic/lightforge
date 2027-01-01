package com.librestatic.lightforge.feature.collections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Every album from a server as a grid, also when their section is hidden from the home. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ServerAlbumsContent(section: RemoteAlbumSection, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val grid = rememberLazyGridState()
    val light = remember { ArrivalLight() }
    val now by rememberUpdatedState(section)
    val calm by rememberUpdatedState(rememberGalleryReducedMotion())
    LaunchedEffect(light) {
        snapshotFlow { now.added }.collect { added ->
            if (added.isEmpty()) return@collect
            // This page is on screen, so from here they count as shown.
            now.onAddedShown()
            snapshotFlow { now.albums.any { it.id in added } }.first { it }
            delay(ArrivalDelayMillis)
            val index = now.albums.indexOfFirst { it.id in added }
            if (index >= 0) grid.scrollToItem(index)
            light.shine(added, calm)
        }
    }
    Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag("collections-servers")) {
        GalleryTopAppBar(
            title = stringResource(R.string.collections_remote_albums),
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.people_back),
            actions = {
                IconButton(onClick = section.onAdd, modifier = Modifier.testTag("collections-servers-add")) {
                    Icon(GalleryIcons.Plus, contentDescription = stringResource(R.string.collections_remote_albums_add))
                }
            },
            // The shell already applied the top inset.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (section.albums.isEmpty()) {
            if (section.loaded) GalleryEmptyState(
                title = stringResource(R.string.collections_remote_albums),
                body = stringResource(R.string.collections_remote_albums_body),
                icon = GalleryIcons.Server,
                actionLabel = stringResource(R.string.collections_remote_albums_add_server),
                onAction = section.onAdd,
                modifier = Modifier.weight(1f).fillMaxSize().padding(bottom = galleryBottomContentPadding(GallerySpacing.Lg)),
            )
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(collectionGridColumns(maxWidth - GallerySpacing.Lg * 2)),
                state = grid,
                modifier = Modifier.fillMaxSize().widthIn(max = 1_200.dp),
                contentPadding = PaddingValues(
                    start = GallerySpacing.Lg, end = GallerySpacing.Lg, top = CollectionTileGap,
                    bottom = galleryBottomContentPadding(GallerySpacing.Lg),
                ),
                horizontalArrangement = Arrangement.spacedBy(CollectionTileGap),
                verticalArrangement = Arrangement.spacedBy(CollectionTileGap),
            ) {
                items(section.albums, key = { it.id }) { album ->
                    CollectionTile(album.asCollectionCard(section.onOpen), section.covers, Modifier.arrivalLight(light, album.id))
                }
            }
        }
    }
}
