package com.librestatic.lightforge.feature.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.TagChipsEditor
import kotlinx.coroutines.delay

/** How long typing in the description pauses before it is saved without waiting for the field to lose focus. */
private const val DescriptionSaveDelayMillis = 800L

/**
 * What the Details panel needs to edit the tags, rating and description of one item. The app supplies the
 * stored values (observed) and the callbacks that write them; [itemId] changes with the item shown.
 */
class DetailsAnnotations(
    val itemId: String,
    val tags: List<String>,
    val rating: Int,
    val description: String,
    /** Tags already in use in the library, most used first, for autocomplete. */
    val availableTags: List<String>,
    val onAddTag: (String) -> Unit,
    val onRemoveTag: (String) -> Unit,
    /** The new rating, 0 to clear. */
    val onRating: (Int) -> Unit,
    val onDescription: (String) -> Unit,
    /** Embeds the stored values in the file's XMP (JPEG); null hides the action. */
    val onWriteToFile: (() -> Unit)? = null,
)

/**
 * Tags, rating and description card of the Details panel. Compact by default: tags and description read as
 * chips and text and open their editors on a tap; the overflow menu holds "Edit tags" and "Write to file".
 */
@Composable
internal fun AnnotationsSection(annotations: DetailsAnnotations) {
    // Keyed by item so a half-typed description never leaks into the next photo; the old field saves on disposal.
    key(annotations.itemId) {
        var editingTags by rememberSaveable { mutableStateOf(false) }
        // Held here (not in the field) so "Write to file" can flush a description that is still being typed.
        var description by remember { mutableStateOf(annotations.description) }
        val hasMenu = annotations.tags.isNotEmpty() || annotations.onWriteToFile != null
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(bottom = 12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.annotations_section),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    if (hasMenu) {
                        AnnotationsMenu(
                            hasTags = annotations.tags.isNotEmpty(),
                            onEditTags = { editingTags = true },
                            onWriteToFile = annotations.onWriteToFile?.let { write ->
                                {
                                    if (description != annotations.description) annotations.onDescription(description)
                                    write()
                                }
                            },
                        )
                    }
                }
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RatingRow(annotations.rating, annotations.onRating, Modifier.offset(x = (-12).dp))
                    TagsBlock(annotations, editingTags) { editingTags = it }
                    DescriptionField(
                        stored = annotations.description,
                        text = description,
                        onTextChange = { description = it },
                        onSave = annotations.onDescription,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnnotationsMenu(hasTags: Boolean, onEditTags: () -> Unit, onWriteToFile: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("details-annotations-menu")) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.annotations_more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (hasTags) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.annotations_edit_tags)) },
                    onClick = {
                        open = false
                        onEditTags()
                    },
                    modifier = Modifier.testTag("details-edit-tags"),
                )
            }
            if (onWriteToFile != null) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(stringResource(R.string.annotations_write_xmp))
                            Text(
                                stringResource(R.string.annotations_write_xmp_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onWriteToFile()
                    },
                    modifier = Modifier.testTag("details-write-xmp"),
                )
            }
        }
    }
}

/** Tags as read-only chips with an add chip, or the full tag editor while [editing]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsBlock(annotations: DetailsAnnotations, editing: Boolean, onEditing: (Boolean) -> Unit) {
    val addLabel = stringResource(R.string.annotations_tag_add)
    if (editing) {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        BackHandler { onEditing(false) }
        TagChipsEditor(
            tags = annotations.tags,
            available = annotations.availableTags,
            onAdd = annotations.onAddTag,
            onRemove = annotations.onRemoveTag,
            label = stringResource(R.string.annotations_tag_hint),
            addLabel = addLabel,
            removeDescriptionFormat = stringResource(R.string.annotations_tag_remove),
            testTagPrefix = "details-tag",
            focusRequester = focusRequester,
            doneLabel = stringResource(R.string.annotations_done),
            onDone = { onEditing(false) },
        )
    } else if (annotations.tags.isEmpty()) {
        AssistChip(
            onClick = { onEditing(true) },
            label = { Text(addLabel) },
            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
            modifier = Modifier.testTag("details-tag-add"),
        )
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            annotations.tags.forEach { tag ->
                SuggestionChip(
                    onClick = { onEditing(true) },
                    label = { Text(tag) },
                    modifier = Modifier.testTag("details-tag-chip-$tag"),
                )
            }
            AssistChip(
                onClick = { onEditing(true) },
                label = { Icon(Icons.Rounded.Add, contentDescription = addLabel, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("details-tag-add"),
            )
        }
    }
}

/** Five stars; tapping the star that is already the rating clears it. */
@Composable
internal fun RatingRow(rating: Int, onRating: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        for (star in 1..5) {
            val filled = star <= rating
            val description = stringResource(R.string.annotations_rating_stars, star)
            IconButton(
                onClick = { onRating(if (star == rating) 0 else star) },
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .testTag("details-rating-$star")
                    .semantics {
                        contentDescription = description
                        role = Role.RadioButton
                        selected = star == rating
                    },
            ) {
                Icon(
                    if (filled) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = null,
                    tint = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * The description; saved when the field loses focus, after a pause in typing, and when the item changes.
 * The state and effects stay composed in both modes; only what is drawn switches between a tappable
 * summary and the text field.
 */
@Composable
private fun DescriptionField(
    stored: String,
    text: String,
    onTextChange: (String) -> Unit,
    onSave: (String) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val currentStored by rememberUpdatedState(stored)
    val currentText by rememberUpdatedState(text)
    val save by rememberUpdatedState(onSave)
    val setText by rememberUpdatedState(onTextChange)
    // A stored value that changed elsewhere (undo, another edit) replaces the text unless it is being typed.
    LaunchedEffect(stored) { if (!focused && currentText != stored) setText(stored) }
    LaunchedEffect(text) {
        if (text != currentStored) {
            delay(DescriptionSaveDelayMillis)
            save(text)
        }
    }
    DisposableEffect(Unit) { onDispose { if (currentText != currentStored) save(currentText) } }

    fun finish() {
        if (currentText != currentStored) save(currentText)
        focused = false
        editing = false
    }

    if (editing) {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        BackHandler { finish() }
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text(stringResource(R.string.annotations_description)) },
            placeholder = { Text(stringResource(R.string.annotations_description_hint)) },
            minLines = 1,
            maxLines = 6,
            trailingIcon = {
                IconButton(onClick = ::finish, modifier = Modifier.testTag("details-description-done")) {
                    Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.annotations_done))
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .testTag("details-description")
                .onFocusChanged { state ->
                    if (focused && !state.isFocused) finish()
                    focused = state.isFocused
                },
        )
    } else if (text.isBlank()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { editing = true }
                .testTag("details-description-add"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Notes, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.annotations_description_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClickLabel = stringResource(R.string.annotations_edit_description), role = Role.Button) { editing = true }
                .testTag("details-description-read"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
