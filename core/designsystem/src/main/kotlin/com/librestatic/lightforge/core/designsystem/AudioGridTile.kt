package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * An audio file in a grid of photos: its cover, or a music note while it has none, and always its name, because
 * nothing in the picture tells one from another. Input and semantics stay in [modifier], as in [MediaGridTile].
 *
 * @param durationMillis 0 while it is not known; then nothing is shown in its place.
 * @param cover draws the picture inside the file over the whole tile; null when it has none.
 */
@Composable
fun AudioGridTile(
    name: String,
    durationMillis: Long,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    selected: Boolean = false,
    selecting: Boolean = false,
    /** Among the files of the device, as the badge of a photo. */
    onServer: Boolean = false,
    cover: (@Composable BoxScope.() -> Unit)? = null,
) {
    // With the details on, the name is under the tile.
    val named = LocalThumbnailTileSettings.current.showDetails
    val length = if (durationMillis > 0) formatVideoDuration(durationMillis) else null
    MediaTileFrame(
        title = name,
        modifier = modifier,
        supporting = {
            Text(
                supportingText.orEmpty(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        if (cover == null) {
            Surface(
                Modifier.matchParentSize(), color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Column(Modifier.padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(GalleryIcons.Music, null, Modifier.size(28.dp))
                    if (!named) {
                        Text(
                            name, Modifier.padding(top = 4.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (length != null) Text(length, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        } else {
            cover()
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(GalleryScrims.Label).padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                if (!named) {
                    Text(
                        name, color = GalleryScrims.Content, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Icon(GalleryIcons.Music, null, Modifier.size(14.dp), GalleryScrims.Content)
                    if (length != null) Text(length, color = GalleryScrims.Content, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        if (onServer) {
            MediaTileBadges(
                isFavorite = false, displayName = null, isVideo = false, onServer = true,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            )
        }
        MediaSelectionOverlay(selected, order = null, shape = mediaTileShape())
        MediaSelectionAffordance(visible = selecting && !selected, onToggle = null, onPicture = cover != null)
    }
}
