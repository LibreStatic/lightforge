package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.album.AlbumWithSidePanel
import com.librestatic.lightforge.feature.album.SidePanelAction
import com.librestatic.lightforge.feature.album.R as AlbumR

/** An album beside the list of the others, which opens them and has the menu of each one. */
@Composable
internal fun AlbumWithSideList(
    album: AlbumSummary,
    virtualAlbums: LazyPagingItems<AlbumSummary>,
    physicalAlbums: LazyPagingItems<AlbumSummary>,
    thumbnails: ThumbnailLoader,
    windowClass: GalleryWindowClass,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    viewModel: GalleryViewModel,
    onShow: (AlbumSummary) -> Unit,
    foldersEditable: Boolean,
    onSlideshow: (SlideshowSource) -> Unit,
    swipeEnabled: Boolean,
    content: @Composable (Modifier) -> Unit,
) {
    AlbumWithSidePanel(
        selectedKey = album.key,
        virtualAlbums = virtualAlbums,
        physicalAlbums = physicalAlbums,
        thumbnails = thumbnails,
        windowClass = windowClass,
        open = open,
        onOpenChange = onOpenChange,
        onAlbumSelect = { next ->
            if (next.key != album.key) {
                viewModel.clearSelection()
                onShow(next)
            }
        },
        swipeEnabled = swipeEnabled,
        actionsOf = albumSidePanelActions(viewModel, foldersEditable, onSlideshow),
        content = content,
    )
}

/** What the menu of each album in the side list offers, with the words of the menu of the album itself. */
@Composable
private fun albumSidePanelActions(
    viewModel: GalleryViewModel,
    /** Whether the folders of the device can be renamed. */
    foldersEditable: Boolean,
    onSlideshow: (SlideshowSource) -> Unit,
): (AlbumSummary) -> List<SidePanelAction> {
    val slideshow = stringResource(AlbumR.string.album_slideshow)
    val rename = stringResource(AlbumR.string.album_rename)
    val renameFolder = stringResource(AlbumR.string.album_rename_folder)
    val delete = stringResource(R.string.album_delete)
    return { album ->
        buildList {
            add(SidePanelAction(slideshow, GalleryIcons.Play) {
                onSlideshow(SlideshowSource.Album(album, AlbumMediaFilter.All, AlbumSort.NewestFirst))
            })
            if (album.key is AlbumKey.Virtual) {
                add(SidePanelAction(rename, GalleryIcons.Rename) { viewModel.beginAlbumRename(album) })
                if (deletableVirtualAlbumId(album.key) != null) {
                    add(SidePanelAction(delete, GalleryIcons.Trash, destructive = true) { viewModel.beginAlbumDelete(album) })
                }
            } else if (foldersEditable) {
                add(SidePanelAction(renameFolder, GalleryIcons.Rename) { viewModel.beginFolderRename(album) })
            }
        }
    }
}
