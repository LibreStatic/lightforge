package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.wholePicture
import com.librestatic.lightforge.core.designsystem.wholePicturePlace
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.PendingSaveSlot

/**
 * An edited copy that is still being saved in the background: the low-quality picture the editor showed, held in the
 * grid until the finished copy takes its place.
 */
@Immutable
data class PendingEditorSave(
    val id: Long,
    val sourceKey: MediaKey,
    val preview: ImageBitmap?,
    val progress: EditorSaveProgress,
    /** The finished copy, once it is published; the tile leaves when that row shows up in the grid. */
    val completedKey: MediaKey? = null,
    /** Where the finished copy is being moved to; see [PendingSaveSlot.completedSortMillis]. */
    val completedSortMillis: Long? = null,
) {
    fun toSlot() = PendingSaveSlot(id, sourceKey, completedKey, completedSortMillis)
}

/**
 * The live list of background saves, read by the placeholder tiles only so a change recomposes a tile and nothing
 * around it. Null where nothing provides it (previews, tests): such a tile shows an empty box.
 */
val LocalPendingEditorSaves = staticCompositionLocalOf<State<List<PendingEditorSave>>?> { null }

/** The grid cell of one background save. Not clickable, not selectable. */
@Composable
internal fun PendingEditorSaveTile(saveId: Long, modifier: Modifier = Modifier) {
    val save = LocalPendingEditorSaves.current?.value?.firstOrNull { it.id == saveId }
    PendingEditorSaveTileContent(save?.preview, modifier.testTag("pending-save-$saveId"))
}

/**
 * Holds the place of the copy with a faded picture and nothing that moves: how far the save is, is told once, by the
 * card at the bottom of the screen.
 */
@Composable
fun PendingEditorSaveTileContent(preview: ImageBitmap?, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.timeline_pending_save_description)
    val ratio = preview?.takeIf { !LocalThumbnailTileSettings.current.cropToFill }?.let { it.width.toFloat() / it.height }
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .wholePicture(ratio)
            .then(if (ratio == null) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier),
    ) {
        if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = PendingSaveAlpha,
                modifier = wholePicturePlace(ratio),
            )
        }
    }
}

private const val PendingSaveAlpha = 0.5f
