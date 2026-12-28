package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapes

/** Choosing the cover over the review: a tap marks a photo and the button confirms it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ManualMomentCoverSheet(photos: ManualMomentPhotos, cover: String, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        ManualMomentCoverPicker(photos, cover, onDismiss)
    }
}

/** What [ManualMomentCoverSheet] shows, on its own so it can be rendered without the sheet. */
@Composable
internal fun ManualMomentCoverPicker(photos: ManualMomentPhotos, cover: String, onDismiss: () -> Unit) {
    var chosen by remember(cover) { mutableStateOf(cover) }
    val picked = chosen.takeIf { it in photos.shown } ?: cover
    Column(Modifier.fillMaxWidth().testTag("manual-moment-cover-sheet")) {
        MemorySheetHeader(stringResource(R.string.manual_moment_cover_choose), stringResource(R.string.memories_cover_choose_body), onDismiss)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(100.dp),
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = 16.dp).selectableGroup()
                .testTag("manual-moment-cover-list"),
            state = rememberLazyGridState((photos.shown.indexOf(cover) - 3).coerceAtLeast(0)),
            contentPadding = PaddingValues(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(photos.shown, key = { _, id -> id }) { index, id ->
                CoverChoice(photos, id, index, id == picked) { chosen = id }
            }
        }
        Button(onClick = { photos.onCover(picked) },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
                .defaultMinSize(minHeight = 52.dp).testTag("manual-moment-cover-apply")) {
            Text(stringResource(R.string.memories_cover_apply), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun CoverChoice(photos: ManualMomentPhotos, id: String, index: Int, selected: Boolean, onSelect: () -> Unit) {
    val description = stringResource(R.string.manual_moment_photo, index + 1, photos.shown.size)
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.aspectRatio(1f).clip(GalleryShapes.Plate).background(colors.surfaceContainerHighest)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .testTag("manual-moment-cover-choice-$id")
            .semantics { contentDescription = description }
            .then(if (selected) Modifier.border(3.dp, colors.primary, GalleryShapes.Plate) else Modifier),
    ) {
        ManualMomentImage(photos.byId[id], ManualMomentTilePixels, photos.loadImage,
            Modifier.fillMaxSize().padding(if (selected) 3.dp else 0.dp))
        if (selected) {
            Surface(Modifier.align(Alignment.TopEnd).padding(8.dp), shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary) {
                Icon(GalleryIcons.Check, contentDescription = null, Modifier.padding(4.dp).size(16.dp))
            }
            Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                ManualMomentCoverLabel(colors.secondaryContainer, colors.onSecondaryContainer)
            }
        }
    }
}

/** Title, one line of explanation and a close button, shared by the sheets of a memory. */
@Composable
internal fun MemorySheetHeader(title: String, body: String, onClose: () -> Unit, closeTag: String = "memory-sheet-close", closeEnabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onClose, enabled = closeEnabled, modifier = Modifier.testTag(closeTag)) {
            Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.memories_close))
        }
    }
}
