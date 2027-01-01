package com.librestatic.lightforge.feature.places

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.MediaGridLayout
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.designsystem.R as DesignR


/** One row of photos with the columns and gap of [layout]. */
@Composable
internal fun PlacePhotoRow(
    photos: List<PlacePhoto>,
    layout: MediaGridLayout,
    sizePx: Int,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
    onPhotoClick: (MediaKey) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(layout.gap)) {
        // Tiles share the row width evenly, so no empty strip is left on the right edge.
        photos.forEach { photo -> PlacePhotoTile(photo, sizePx, thumbnail, Modifier.weight(1f)) { onPhotoClick(photo.key) } }
        // A last row that is not full keeps its tiles as wide as the others.
        repeat((layout.columns - photos.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
    }
}

/** One photo or video of a place, with the tile every other grid uses. */
@Composable
private fun PlacePhotoTile(
    photo: PlacePhoto,
    sizePx: Int,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val isVideo = photo.kind == MediaKind.Video
    val date = mediaTileDate(photo.timelineSortMillis)
    val action = stringResource(if (isVideo) DesignR.string.media_tile_action_open else R.string.places_open_photo)
    val base = when {
        isVideo -> listOfNotNull(videoDurationDescription(photo.durationMillis, photo.detailsPending), date).joinToString(", ")
        date != null -> stringResource(R.string.places_open_photo_dated, date)
        else -> action
    }
    val description = mediaTileDescription(
        // The name comes first: the simple view does not show it.
        listOfNotNull(photo.displayName?.takeIf { it.isNotBlank() }, base).joinToString(", "),
        isFavorite = photo.isFavorite,
        displayName = photo.displayName,
        isVideo = isVideo,
    )
    val (bitmap, failed) = rememberPlacePicture(photo, sizePx, thumbnail)
    val press = rememberMediaTilePress()
    MediaGridTile(
        press = press,
        mediaKey = photo.key,
        kind = photo.kind,
        title = photo.displayName.orEmpty(),
        displayName = photo.displayName,
        isFavorite = photo.isFavorite,
        durationMillis = photo.durationMillis,
        bitmap = bitmap,
        failed = failed,
        sizePx = sizePx,
        modifier = modifier
            .testTag("places-photo-${photo.key.volumeName}-${photo.key.mediaStoreId}")
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(action) { onClick(); true }
            }
            .clickable(press.source, press.indication, onClickLabel = action, role = Role.Button, onClick = onClick),
        supportingText = date,
        detailsPending = photo.detailsPending,
        placeholderIcon = if (isVideo) GalleryIcons.Video else GalleryIcons.Image,
    )
}

/** Keeps the picture at hand while the one for a new [sizePx] arrives, so changing the view does not blink. */
@Composable
internal fun rememberPlacePicture(
    photo: PlacePhoto,
    sizePx: Int,
    thumbnail: (suspend (MediaKey, Int) -> Bitmap?)?,
): MediaTilePicture {
    var picture by remember(photo.key, photo.generation) { mutableStateOf(MediaTilePicture(null)) }
    if (thumbnail != null)
        LaunchedEffect(photo.key, photo.generation, sizePx) {
            picture = thumbnail(photo.key, sizePx)?.let { MediaTilePicture(it) } ?: picture.copy(failed = true)
        }
    return picture
}
