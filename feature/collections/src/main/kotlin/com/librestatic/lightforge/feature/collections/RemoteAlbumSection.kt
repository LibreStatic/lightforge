package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.navigationPanelEndSpace
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader

/** An album whose photos are in a folder of the user's own server. */
data class RemoteAlbumCard(
    val id: String,
    val title: String,
    val serverName: String,
    /** Belongs to [RemoteAlbumSection.covers], not to the photos of the device. */
    val cover: MediaKey?,
)

/** The albums from servers on the Collections home. */
class RemoteAlbumSection(
    val albums: List<RemoteAlbumCard>,
    val covers: ThumbnailLoader?,
    val onOpen: (RemoteAlbumCard) -> Unit,
    val onAdd: () -> Unit,
    /** False until it is known which albums there are, so that nobody who has some is told to add the first one. */
    val loaded: Boolean = true,
    /** The albums added a moment ago, which the home has to show. */
    val added: Set<String> = emptySet(),
    val onAddedShown: () -> Unit = {},
) {
    /** What the home shows: the albums or, when it is sure that there are none, how to add one. */
    val visible: Boolean
        get() = albums.isNotEmpty() || loaded
}

/** The place of the section while it has no albums. */
@Composable
internal fun RemoteAlbumsEmpty(onAdd: () -> Unit) {
    val scale = LocalDensity.current.fontScale
    Surface(
        Modifier.fillMaxWidth().padding(bottom = CollectionTileGap).testTag("collections-remote-empty"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = GallerySpacing.Lg, vertical = 12.dp).navigationPanelEndSpace()) {
            val text: @Composable (Modifier) -> Unit = {
                Text(stringResource(R.string.collections_remote_albums_body), it, style = MaterialTheme.typography.bodyMedium)
            }
            val button: @Composable () -> Unit = {
                FilledTonalButton(
                    onAdd,
                    Modifier.heightIn(min = 48.dp).testTag("collections-remote-add"),
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(GalleryIcons.Plus, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.collections_remote_albums_add_server))
                }
            }
            if (maxWidth >= 400.dp * scale) {
                Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg), verticalAlignment = Alignment.CenterVertically) {
                    text(Modifier.weight(1f))
                    button()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    text(Modifier)
                    button()
                }
            }
        }
    }
}

internal fun RemoteAlbumCard.asCollectionCard(onOpen: (RemoteAlbumCard) -> Unit) =
    CollectionCardSpec(
        key = "remote:$id",
        title = title,
        body = serverName,
        onClick = { onOpen(this) },
        icon = GalleryIcons.Server,
        cover = cover,
        tag = "collections-remote-$title",
        badge = GalleryIcons.Server.takeIf { cover != null },
    )
