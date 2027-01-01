package com.librestatic.lightforge.feature.privatealbum

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.model.MediaKind

/**
 * The photos and videos of the open private album, with the tiles of Photos. The pictures stay encrypted until
 * one is opened, so a tile shows the kind of file instead of a picture.
 */
@Composable
internal fun PrivateAlbumGrid(
    media: List<PrivateMediaEntity>,
    onOpen: (PrivateMediaEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    AdaptiveMediaGrid(
        modifier = modifier,
        gridModifier = Modifier.testTag("private-grid"),
        details = LocalThumbnailTileSettings.current.showDetails,
    ) { layout ->
        val sizePx = layout.cellSizePx(density)
        items(media, key = { it.id }) { item -> PrivateMediaTile(item, sizePx) { onOpen(item) } }
    }
}

@Composable
private fun PrivateMediaTile(item: PrivateMediaEntity, sizePx: Int, onOpen: () -> Unit) {
    val isVideo = item.mediaKind == "video"
    val type = if (isVideo) videoDurationDescription(item.durationMillis) else stringResource(R.string.private_photo)
    val size = Formatter.formatShortFileSize(LocalContext.current, item.containerSizeBytes)
    val description = mediaTileDescription(
        "${item.originalDisplayName}, $type",
        isFavorite = false,
        displayName = item.originalDisplayName,
        isVideo = isVideo,
        supportingText = size,
    )
    MediaGridTile(
        mediaKey = null,
        kind = if (isVideo) MediaKind.Video else MediaKind.Image,
        title = item.originalDisplayName,
        displayName = item.originalDisplayName,
        // Private items have no favorite state.
        isFavorite = false,
        durationMillis = item.durationMillis,
        bitmap = null,
        sizePx = sizePx,
        modifier = Modifier
            .testTag("private-media-${item.id}")
            .clearAndSetSemantics {
                contentDescription = description
                onClick { onOpen(); true }
            }
            .clickable(onClick = onOpen),
        supportingText = size,
        placeholderIcon = if (isVideo) GalleryIcons.Video else GalleryIcons.Image,
    )
}
