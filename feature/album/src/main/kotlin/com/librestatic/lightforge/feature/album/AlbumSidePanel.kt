package com.librestatic.lightforge.feature.album

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.FilledTonalIconButton
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySidePanelMetrics
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.designsystem.rememberCoverPicture
import com.librestatic.lightforge.core.designsystem.sidePanelSwipe
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/**
 * Album grid with a swipeable start-edge panel listing the sibling albums: the user's albums when
 * an album is open, device folders when a folder is open. The two are different objects with
 * different operations, so they never share one list. The panel pushes the
 * grid rather than covering it, so the grid reflows to fewer columns while it is shown. It can
 * always be hidden, including on large screens.
 */
@Composable
fun AlbumWithSidePanel(
    selectedKey: AlbumKey,
    virtualAlbums: LazyPagingItems<AlbumSummary>,
    physicalAlbums: LazyPagingItems<AlbumSummary>,
    thumbnails: ThumbnailLoader,
    windowClass: GalleryWindowClass,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    onAlbumSelect: (AlbumSummary) -> Unit,
    modifier: Modifier = Modifier,
    swipeEnabled: Boolean = true,
    /** What can be done with an album or folder of the list without opening it; null or empty shows no menu. */
    actionsOf: ((AlbumSummary) -> List<SidePanelAction>)? = null,
    content: @Composable (Modifier) -> Unit,
) {
    val panelWidth = GallerySidePanelMetrics.width(windowClass)
    val panelWidthPx = with(LocalDensity.current) { panelWidth.toPx() }
    val progress = remember { Animatable(if (open) 1f else 0f) }
    val scope = rememberCoroutineScope()
    val currentOnOpenChange by rememberUpdatedState(onOpenChange)
    // The swipe handler outlives recompositions, so it must read the latest values.
    val currentOpen by rememberUpdatedState(open)
    LaunchedEffect(open) { if (progress.targetValue != (if (open) 1f else 0f)) progress.animateTo(if (open) 1f else 0f) }
    Row(
        modifier.sidePanelSwipe(progress, panelWidthPx, scope, LocalLayoutDirection.current, enabled = swipeEnabled) { settled ->
            if (settled != currentOpen) currentOnOpenChange(settled)
        },
    ) {
        if (progress.value > 0f) {
            Box(Modifier.width(panelWidth * progress.value).fillMaxHeight().clipToBounds()) {
                AlbumSidePanel(
                    selectedKey = selectedKey,
                    virtualAlbums = virtualAlbums,
                    physicalAlbums = physicalAlbums,
                    thumbnails = thumbnails,
                    onAlbumSelect = onAlbumSelect,
                    actionsOf = actionsOf,
                    modifier = Modifier.requiredWidth(panelWidth).fillMaxHeight().align(Alignment.CenterEnd),
                )
            }
        }
        content(Modifier.weight(1f))
    }
}

@Composable
private fun AlbumSidePanel(
    selectedKey: AlbumKey,
    virtualAlbums: LazyPagingItems<AlbumSummary>,
    physicalAlbums: LazyPagingItems<AlbumSummary>,
    thumbnails: ThumbnailLoader,
    onAlbumSelect: (AlbumSummary) -> Unit,
    actionsOf: ((AlbumSummary) -> List<SidePanelAction>)?,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val siblings = if (selectedKey is AlbumKey.Virtual) virtualAlbums else physicalAlbums
    val group = if (selectedKey is AlbumKey.Virtual) "virtual" else "physical"
    val label = stringResource(
        if (selectedKey is AlbumKey.Virtual) R.string.album_side_panel_label else R.string.album_side_panel_folders_label,
    )
    LaunchedEffect(Unit) {
        val index = siblings.itemSnapshotList.indexOfFirst { it?.key == selectedKey }
        if (index > 0) listState.scrollToItem(index)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.testTag("album-side-panel").semantics { paneTitle = label },
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(siblings.itemCount, key = { "$group:${siblings.itemSnapshotList.getOrNull(it)?.key ?: it}" }) { index ->
                siblings[index]?.let { SidePanelAlbum(it, it.key == selectedKey, thumbnails, onAlbumSelect, actionsOf?.invoke(it).orEmpty()) }
            }
        }
    }
}

@Composable
private fun SidePanelAlbum(
    album: AlbumSummary,
    selected: Boolean,
    loader: ThumbnailLoader,
    onSelect: (AlbumSummary) -> Unit,
    actions: List<SidePanelAction>,
) {
    val name = album.name ?: stringResource(R.string.album_untitled)
    val count = if (album.availability == AlbumAvailability.VolumeUnavailable) {
        stringResource(R.string.album_volume_unavailable)
    } else {
        pluralStringResource(R.plurals.album_item_count, album.itemCount.toInt(), album.itemCount)
    }
    val about = listOfNotNull(count, album.latestSortMillis?.takeIf { it > 0 && album.itemCount > 0 }?.let { mediaTileDate(it) }).joinToString(" · ")
    val (bitmap, failed) = rememberCoverPicture(loader, album.cover)
    val shape = MaterialTheme.shapes.medium
    val colors = MaterialTheme.colorScheme
    // The menu is beside the album and not inside: what reads the screen aloud takes the album as one thing.
    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (selected) colors.secondaryContainer else colors.surfaceContainerLow)
                .clickable { onSelect(album) }
                .padding(4.dp)
                .testTag("album-side-panel-item-${album.key}")
                .clearAndSetSemantics {
                    contentDescription = listOfNotNull(name, album.parentPath, about).joinToString(". ")
                    this.selected = selected
                    onClick { onSelect(album); true }
                },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(shape)
                    .background(colors.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let {
                    Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize())
                } ?: if (failed) BrokenMediaPlate(isVideo = false)
                else Icon(GalleryIcons.Album, contentDescription = null, tint = colors.onSurfaceVariant)
                if (selected) Box(Modifier.matchParentSize().border(3.dp, colors.primary, shape))
            }
            val textColor = if (selected) colors.onSecondaryContainer else colors.onSurface
            Text(name, style = MaterialTheme.typography.labelLarge, color = textColor, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            album.parentPath?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = textColor,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(about, style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (actions.isNotEmpty()) SidePanelMenu(name, actions, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

/** One entry of the menu of an album in the panel. */
class SidePanelAction(val label: String, val icon: ImageVector, val destructive: Boolean = false, val onClick: () -> Unit)

@Composable
private fun SidePanelMenu(name: String, actions: List<SidePanelAction>, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        // Over a photo, so it brings its own background.
        FilledTonalIconButton(onClick = { open = true }, modifier = Modifier.testTag("album-side-panel-menu-$name")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.album_side_panel_more, name))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                GalleryMenuItem(
                    text = action.label,
                    icon = action.icon,
                    destructive = action.destructive,
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}
