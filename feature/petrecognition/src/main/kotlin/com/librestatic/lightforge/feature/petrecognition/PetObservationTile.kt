package com.librestatic.lightforge.feature.petrecognition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.MediaSelectionAffordance
import com.librestatic.lightforge.core.designsystem.MediaSelectionOverlay
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.MediaTileStatusBadge
import com.librestatic.lightforge.core.designsystem.mediaTileShape
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress

/** The most photos one edit can change. */
internal const val MaxSelectedPetPhotos = 2000

/** Adds [id] to the selection, or takes it out. A full selection stays as it is. */
internal fun toggledPetSelection(selection: Set<String>, id: String): Set<String> = when {
    id in selection -> selection - id
    selection.size < MaxSelectedPetPhotos -> selection + id
    else -> selection
}

/**
 * One photo of an animal, square like the tiles of Photos. The whole tile selects it. An animal the app could not
 * tell apart says so on the photo, because it needs a kind before it can join a group.
 */
@Composable
internal fun PetObservationTile(
    observation: PetObservationCard,
    repository: PetIdentityRepository,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val species = speciesName(observation.species)
    val press = rememberMediaTilePress()
    var ratio by remember(observation.id) { mutableStateOf<Float?>(null) }
    val whole = ratio.takeIf { !LocalThumbnailTileSettings.current.cropToFill }
    MediaTileFrame(
        title = species,
        pictureRatio = whole,
        press = press,
        supportingLines = 0,
        modifier = modifier
            .testTag("pet-select-${observation.id}")
            .semantics { contentDescription = species }
            .toggleable(value = selected, interactionSource = press.source, indication = press.indication, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() }),
    ) {
        Box(
            Modifier.fillMaxSize().then(if (whole == null) Modifier.background(MaterialTheme.colorScheme.surfaceVariant) else Modifier).clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
        ) {
            if (whole == null) Icon(GalleryIcons.Pet, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
            PetObservationImage(
                observation, repository, Modifier.fillMaxSize(),
                if (LocalThumbnailTileSettings.current.cropToFill) ContentScale.Crop else ContentScale.Fit,
                onPicture = { picture -> ratio = picture?.let { it.width.toFloat() / it.height } },
            )
            // The detailed view already says it under the photo.
            if (observation.species == PetSpecies.Uncertain && !LocalThumbnailTileSettings.current.showDetails) {
                MediaTileStatusBadge(species, Modifier.align(Alignment.BottomStart).padding(6.dp))
            }
            MediaSelectionAffordance(visible = enabled && !selected)
            MediaSelectionOverlay(selected, shape = mediaTileShape())
        }
    }
}
