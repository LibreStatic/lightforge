package com.librestatic.lightforge.feature.folders

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import com.librestatic.lightforge.core.designsystem.LocalShowVideoDuration
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.MediaTileVisuals
import com.librestatic.lightforge.core.designsystem.mediaDragOut
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

/** "3.2 MB · Jul 10, 2026": the second line of a file in the list view and in the detailed grid. */
@Composable
fun fileSummaryText(sizeBytes: Long, dateMillis: Long): String {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(
        context,
        dateMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
    )
    return Formatter.formatShortFileSize(context, sizeBytes) + " · " + date
}

/** On a phone the size and the date do not fit in one line of a tile. */
internal const val FileSupportingLines = 2

/**
 * What TalkBack says for a file: its name first, because the grid does not show it. The size and the date follow
 * where the person can see them: in the detailed grid and in the list, which passes [summaryShown].
 */
@Composable
internal fun fileDescription(
    media: TimelineMedia,
    summaryShown: Boolean = LocalThumbnailTileSettings.current.showDetails,
): String {
    val isVideo = media.kind == MediaKind.Video
    val type = if (isVideo) videoDurationDescription(media.durationMillis, media.detailsPending) else stringResource(R.string.folders_photo)
    return mediaTileDescription(
        listOfNotNull(media.displayName?.takeIf { it.isNotBlank() }, type).joinToString(", "),
        media.isFavorite,
        media.displayName,
        isVideo,
    ) + if (summaryShown) ", " + fileSummaryText(media.sizeBytes, media.timelineSortMillis) else ""
}

/** A file of the open folder in the grid: the same tile as in Photos. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderMediaTile(
    media: TimelineMedia,
    loader: ThumbnailLoader?,
    sizePx: Int,
    selecting: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    dragOut: Boolean = false,
) {
    val (bitmap, failed) = rememberMediaTilePicture(loader, ThumbnailRequest(media.key, media.generationModified, sizePx, sizePx))
    val selectLabel = stringResource(R.string.folders_select_action)
    val description = fileDescription(media)
    val press = rememberMediaTilePress()
    MediaGridTile(
        press = press,
        mediaKey = media.key,
        kind = media.kind,
        title = media.displayName.orEmpty(),
        displayName = media.displayName,
        isFavorite = media.isFavorite,
        durationMillis = media.durationMillis,
        bitmap = bitmap,
        failed = failed,
        sizePx = sizePx,
        modifier = Modifier
            .testTag("folder-media-${media.key.volumeName}-${media.key.mediaStoreId}")
            .clearAndSetSemantics {
                contentDescription = description
                if (selecting) this.selected = selected
                this.onClick { onClick(); true }
                this.onLongClick(selectLabel) { onLongClick(); true }
            }
            .combinedClickable(press.source, press.indication, onLongClickLabel = selectLabel, onLongClick = onLongClick, onClick = onClick)
            // Mouse or stylus only: the explorer's own selection is not the library selection, so a tile carries itself.
            .mediaDragOut(media.key, media.kind, selected = false, thumbnail = bitmap, enabled = dragOut && !media.isTrashed && !media.isHiddenOverlay, touchAllowed = false),
        supportingText = fileSummaryText(media.sizeBytes, media.timelineSortMillis),
        supportingLines = FileSupportingLines,
        detailsPending = media.detailsPending,
        selected = selected,
        selecting = selecting,
    )
}

/**
 * A hidden file in the file grid: the same tile as the other files, with its own thumbnail, faded, and a hidden
 * marker. The system gallery excludes it, so a tap opens it in whichever app handles the file.
 */
@Composable
internal fun FolderHiddenTile(item: HiddenItemUi, loader: ThumbnailLoader?, sizePx: Int, onClick: () -> Unit) {
    val (bitmap, failed) = hiddenThumbnail(item, loader, sizePx)
    val description = hiddenDescription(item, sizeShown = LocalThumbnailTileSettings.current.showDetails)
    val press = rememberMediaTilePress()
    MediaTileFrame(
        title = item.name,
        pictureRatio = wholePictureRatio(bitmap),
        press = press,
        modifier = Modifier
            .testTag("folder-hidden-item-${item.mediaStoreId}")
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                this.onClick { onClick(); true }
            }
            .clickable(press.source, press.indication, role = Role.Button, onClick = onClick),
        supportingLines = FileSupportingLines,
        supporting = {
            Text(
                fileSummaryText(item.sizeBytes, item.dateMillis),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = FileSupportingLines,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        // The length of a hidden video is not known: its badge is only the play mark.
        CompositionLocalProvider(LocalShowVideoDuration provides false) {
            MediaTileVisuals(
                mediaKey = null,
                kind = if (item.isVideo) MediaKind.Video else MediaKind.Image,
                displayName = item.name,
                isFavorite = false,
                durationMillis = 0L,
                bitmap = bitmap,
                sizePx = sizePx,
                cropToFill = LocalThumbnailTileSettings.current.cropToFill,
                imageAlpha = { 1f - HiddenFileScrimAlpha },
                failed = failed,
                status = { HiddenFileChip() },
            )
        }
    }
}
