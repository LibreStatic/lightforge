package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.MediaTileClick
import com.librestatic.lightforge.core.designsystem.VideoDurationBadge
import com.librestatic.lightforge.core.designsystem.mediaTileClick
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileInput
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.folders.FolderListRow
import com.librestatic.lightforge.feature.folders.fileSummaryText
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.librestatic.lightforge.core.designsystem.R as DesignR

/** A photo, video or sound of a server as a row of the list view. */
@Composable
internal fun RemoteMediaRow(
    ref: RemoteMediaRef,
    pictures: RemotePictures,
    generation: Any?,
    selected: Boolean,
    selecting: Boolean,
    /** Not while folders are being selected. */
    enabled: Boolean,
    onClick: (MediaTileClick) -> Unit,
    onToggle: () -> Unit,
) {
    val picture = rememberRemotePicture(ref, pictures, generation)
    val interaction = remember { MutableInteractionSource() }
    val video = ref.kind == MediaKind.Video
    val audio = ref.isAudio
    val date = mediaTileDate(ref.modifiedMillis)
    val kind = stringResource(
        if (audio) R.string.remote_albums_filter_audio else if (video) R.string.remote_albums_video else R.string.remote_albums_photo,
    )
    val missing = if (picture.missing && !audio) stringResource(R.string.remote_albums_no_thumbnail) else null
    val arriving = video && remember(ref, pictures) { pictures.arriving.map { ref in it }.distinctUntilChanged() }
        .collectAsState(ref in pictures.arriving.value).value
    val preparing = if (arriving) stringResource(DesignR.string.video_start_arriving_description) else null
    val tag = if (audio) "remote-audio-" else "remote-media-"
    FolderListRow(
        title = ref.name,
        supporting = fileSummaryText(ref.size, ref.modifiedMillis),
        selected = selected,
        selecting = selecting,
        modifier = Modifier.testTag(tag + ref.name)
            .mediaTileSemantics(
                description = listOfNotNull(kind, ref.name, date, missing, preparing).joinToString(", "),
                selected = selected,
                selectionMode = selecting,
                onOpen = { onClick(MediaTileClick.Open) },
                onToggleSelection = onToggle,
            )
            .then(if (enabled) Modifier.mediaTileInput(interaction, { onClick(mediaTileClick(selecting, it)) }, { onToggle() }) else Modifier.alpha(0.5f)),
    ) {
        val placeholder = if (audio) GalleryIcons.Music else placeholderFor(ref.kind)
        if (audio && picture.bitmap == null) Icon(placeholder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else RemotePictureBox(picture, placeholder, Modifier.fillMaxSize()) {
            if (arriving) VideoDurationBadge(0, Modifier.align(Alignment.BottomEnd), arriving = true)
        }
    }
}

/** A file that is not a photo or a video, or that is still being looked at, as a row. */
@Composable
internal fun RemoteOtherFileRow(ref: RemoteMediaRef, looking: Boolean) {
    val label = stringResource(if (looking) R.string.remote_checking_file else R.string.remote_other_file, ref.name)
    FolderListRow(
        title = ref.name,
        supporting = fileSummaryText(ref.size, ref.modifiedMillis),
        selected = false,
        selecting = false,
        modifier = Modifier.testTag("remote-other-${ref.name}").semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        if (!looking) Icon(GalleryIcons.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A folder of a server as a row, with how much it has when that is known. */
@Composable
internal fun RemoteFolderRow(
    name: String,
    link: Boolean,
    connectionId: String,
    path: RemotePath,
    pictures: RemotePictures,
    generation: Any?,
    enabled: Boolean,
    onClick: () -> Unit,
    below: String? = null,
    previews: List<RemoteMediaRef>?,
    facts: RemoteFolderFacts? = null,
    selected: Boolean = false,
    selecting: Boolean = false,
    onSelect: (() -> Unit)? = null,
) {
    val label = stringResource(if (link) R.string.remote_albums_link else R.string.remote_view_folder, name)
    val about = facts?.text()
    val interaction = remember { MutableInteractionSource() }
    val cover = previews?.firstOrNull()
    val picture = rememberRemotePicture(cover, pictures, generation)
    FolderListRow(
        title = name,
        supporting = listOfNotNull(about, below).joinToString(" · "),
        selected = selected,
        selecting = selecting,
        dimmed = !enabled,
        modifier = Modifier.testTag("remote-folder-$name")
            .hoverable(interaction)
            .combinedClickable(enabled = enabled, role = Role.Button, onLongClick = onSelect, onClick = if (selecting && onSelect != null) onSelect else onClick)
            .semantics {
                contentDescription = listOfNotNull(label, below, about).joinToString(", ")
                if (selecting) this.selected = selected
            },
    ) {
        if (cover != null && picture.bitmap != null) RemotePictureBox(picture, GalleryIcons.Folder, Modifier.fillMaxSize())
        else Icon(GalleryIcons.Folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
