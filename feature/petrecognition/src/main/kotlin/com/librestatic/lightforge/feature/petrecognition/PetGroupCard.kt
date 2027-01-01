package com.librestatic.lightforge.feature.petrecognition

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem

/**
 * One pet group in the Groups grid: cover, name, photo count and an overflow menu. Tapping opens the group
 * (or toggles it while a selection is active); long-pressing starts or extends a selection for merging.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PetGroupCard(
    identity: PetIdentityCard,
    repository: PetIdentityRepository,
    selected: Boolean,
    selecting: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    onToggleSelected: () -> Unit,
    onRename: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics { this.selected = selected }
            .combinedClickable(enabled = enabled, onClick = { if (selecting) onToggleSelected() else onOpen() }, onLongClick = onToggleSelected),
        colors = if (selected) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) else CardDefaults.cardColors(),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Icon(GalleryIcons.Pet, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center).size(40.dp))
            identity.representative?.let { PetObservationImage(it, repository, Modifier.fillMaxSize(), ContentScale.Crop) }
            if (selected) Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp),
            ) { Icon(GalleryIcons.Check, contentDescription = null, modifier = Modifier.padding(4.dp)) }
        }
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(identity.name ?: speciesName(identity.species), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val count = identity.photoCount.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
                Text(pluralStringResource(R.plurals.pet_suggestion_photos, count, count), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(enabled = enabled, onClick = { menuOpen = true }, modifier = Modifier.testTag("pet-group-menu-${identity.id}")) {
                    Icon(GalleryIcons.More, contentDescription = stringResource(R.string.pet_more))
                }
                GalleryDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }) {
                    GalleryMenuItem(text = stringResource(R.string.pet_open_group), onClick = { menuOpen = false; onOpen() }, testTag = "pet-open-${identity.id}")
                    GalleryMenuItem(text = stringResource(R.string.pet_rename), onClick = { menuOpen = false; onRename() }, testTag = "pet-rename-${identity.id}")
                }
            }
        }
    }
}
