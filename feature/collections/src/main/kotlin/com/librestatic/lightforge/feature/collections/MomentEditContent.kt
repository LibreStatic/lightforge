package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

/** A saved memory as its editor opened it. */
class MomentEditSession(
    val momentId: String,
    val sources: List<TimelineMedia>,
    /** Screenshots and documents among [sources]. */
    val special: Set<MediaKey>,
    /** How many photos it had: a memory that was already larger than the limit can still be edited. */
    val openedWith: Int,
)

/** The edits of a saved memory, starting from what it already has. */
fun momentEdits(title: String?, includeSpecial: Boolean, cover: MediaKey?) =
    ManualMomentEdits(title.orEmpty(), includeSpecial, cover?.let(::manualSourceId))

/**
 * Editing a saved memory with the same screen that creates one. Nothing changes until [onSave],
 * which gets everything at once; the people of the memory are chosen in their own sheet.
 */
@Composable
fun MomentEditContent(
    session: MomentEditSession,
    edits: ManualMomentEdits,
    /** What the memory is called while its title is empty. */
    titleHint: String,
    thumbnailLoader: ThumbnailLoader?,
    busy: Boolean,
    error: Boolean,
    notice: String?,
    people: MomentParticipantsSnapshot?,
    onPeople: () -> Unit,
    onAdd: () -> Unit,
    onSave: (title: String, order: List<MediaKey>, includeSpecial: Boolean, cover: MediaKey) -> Unit,
    onCancel: () -> Unit,
) = MomentEditScreen(session, edits, titleHint, busy, error, notice, people, onPeople, onAdd, onSave, onCancel) { media, size ->
    thumbnailLoader?.load(ThumbnailRequest(media.key, media.generationModified, size, size))?.asImageBitmap()
}

@Composable
internal fun MomentEditScreen(
    session: MomentEditSession,
    edits: ManualMomentEdits,
    titleHint: String,
    busy: Boolean,
    error: Boolean,
    notice: String?,
    people: MomentParticipantsSnapshot?,
    onPeople: () -> Unit,
    onAdd: () -> Unit,
    onSave: (title: String, order: List<MediaKey>, includeSpecial: Boolean, cover: MediaKey) -> Unit,
    onCancel: () -> Unit,
    loadImage: ManualMomentImageLoader,
) {
    var leaving by rememberSaveable(session.momentId) { mutableStateOf(false) }
    val purpose = ManualMomentPurpose(
        title = stringResource(R.string.memories_edit),
        save = stringResource(R.string.memories_save_changes),
        error = stringResource(R.string.memories_edit_error),
        titleHint = titleHint,
        limit = maxOf(MaxMemoryPhotos, session.openedWith),
        keepsHidden = true,
        extra = { enabled -> PeopleRow(people, enabled, onPeople) },
    )
    ManualMomentScreen("edit:${session.momentId}", session.sources, busy, error, onSave,
        onCancel = { if (edits.untouched) onCancel() else leaving = true },
        special = session.special, edits = edits, purpose = purpose, onAdd = onAdd, notice = notice, loadImage = loadImage)
    if (leaving) DiscardDialog(onKeep = { leaving = false }) {
        leaving = false
        onCancel()
    }
}

@Composable
private fun PeopleRow(people: MomentParticipantsSnapshot?, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface, shape = GalleryShapes.Card,
        modifier = Modifier.fillMaxWidth().testTag("moment-participants-edit")) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(GalleryIcons.User, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.memories_people), style = MaterialTheme.typography.titleSmall)
                if (people != null) {
                    val automatic = people.mode == MomentParticipantsMode.Automatic
                    val count = (if (automatic) people.automaticIds else people.selectedIds).size
                    Text(pluralStringResource(if (automatic) R.plurals.memories_people_automatic else R.plurals.memories_people_manual, count, count),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Icon(GalleryIcons.ChevronForward, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DiscardDialog(onKeep: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(R.string.memories_discard_title)) },
        text = { Text(stringResource(R.string.memories_discard_body)) },
        dismissButton = {
            TextButton(onClick = onKeep, modifier = Modifier.testTag("moment-edit-keep")) { Text(stringResource(R.string.memories_keep_editing)) }
        },
        confirmButton = {
            TextButton(onClick = onDiscard, modifier = Modifier.testTag("moment-edit-discard")) { Text(stringResource(R.string.memories_discard)) }
        },
    )
}
