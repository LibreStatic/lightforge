package com.librestatic.lightforge.feature.folders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture

/** The side of the picture of a row, and the height of a row with it. */
private val RowPicture = 56.dp
val FolderListRowHeight = 72.dp

/**
 * One line of the list view, of the device and of a server alike: the picture, the name and what is said below it.
 * How it is pressed and read aloud comes in [modifier].
 */
@Composable
fun FolderListRow(
    title: String,
    supporting: String,
    selected: Boolean,
    selecting: Boolean,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    /** Before the name. */
    lead: (@Composable () -> Unit)? = null,
    /** Under the supporting text. */
    below: @Composable ColumnScope.() -> Unit = {},
    /** At the end of the row. */
    trailing: (@Composable () -> Unit)? = null,
    picture: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().alpha(if (dimmed) 0.6f else 1f).clip(MaterialTheme.shapes.medium).then(modifier),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
        border = if (selected) BorderStroke(2.dp, colors.primary) else null,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(RowPicture)) {
                Box(
                    Modifier.fillMaxSize().clip(MaterialTheme.shapes.small).background(colors.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                    content = picture,
                )
                if (selecting) SelectionCheck(selected, Modifier.align(Alignment.TopStart).padding(2.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    lead?.invoke()
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                // Nothing is known yet of some folders, and an empty line would push the name up.
                if (supporting.isNotEmpty()) {
                    Text(
                        supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                below()
            }
            trailing?.invoke()
        }
    }
}

/** A photo or video as a row: small thumbnail, name, then size and date. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderMediaRow(
    media: TimelineMedia,
    loader: ThumbnailLoader?,
    selecting: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val request = ThumbnailRequest(media.key, media.generationModified, FolderRowThumbnailPx, FolderRowThumbnailPx)
    val (bitmap, failed) = rememberMediaTilePicture(loader, request)
    val selectLabel = stringResource(R.string.folders_select_action)
    val selectedState = stringResource(R.string.folders_selected_state)
    val description = fileDescription(media, summaryShown = true)
    FolderListRow(
        title = media.displayName.orEmpty(),
        supporting = fileSummaryText(media.sizeBytes, media.timelineSortMillis),
        selected = selected,
        selecting = selecting,
        modifier = Modifier
            .testTag("folder-media-${media.key.volumeName}-${media.key.mediaStoreId}")
            .clearAndSetSemantics {
                contentDescription = description
                if (selecting) {
                    this.selected = selected
                    if (selected) stateDescription = selectedState
                }
                this.onClick { onClick(); true }
                this.onLongClick(selectLabel) { onLongClick(); true }
            }
            .combinedClickable(onLongClickLabel = selectLabel, onLongClick = onLongClick, onClick = onClick),
    ) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: if (failed) BrokenMediaPlate(media.kind == MediaKind.Video, Modifier.align(Alignment.Center)) else Unit
    }
}

/** What a row asks of a thumbnail loader. */
const val FolderRowThumbnailPx = 256

/** The switch between the grid and the list, for the folders or for the files. */
@Composable
fun FolderListMenuItem(files: Boolean, asList: Boolean, onChange: (Boolean) -> Unit, onDone: () -> Unit) =
    GalleryMenuItem(
        text = stringResource(if (files) R.string.folders_view_files_as_list else R.string.folders_view_as_list),
        icon = GalleryIcons.ViewList,
        checked = asList,
        testTag = if (files) "folder-file-view-list" else "folder-view-list",
        onClick = {
            onDone()
            onChange(!asList)
        },
    )
