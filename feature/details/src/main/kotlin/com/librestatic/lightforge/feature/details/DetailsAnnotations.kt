package com.librestatic.lightforge.feature.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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

/** Tags, rating and description card of the Details panel. */
@Composable
internal fun AnnotationsSection(annotations: DetailsAnnotations) {
    // Keyed by item so a half-typed description never leaks into the next photo; the old field saves on disposal.
    key(annotations.itemId) {
        DetailsSection("annotations", Icons.Rounded.Sell, stringResource(R.string.annotations_section)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TagChipsEditor(
                    tags = annotations.tags,
                    available = annotations.availableTags,
                    onAdd = annotations.onAddTag,
                    onRemove = annotations.onRemoveTag,
                    label = stringResource(R.string.annotations_tag_hint),
                    addLabel = stringResource(R.string.annotations_tag_add),
                    removeDescriptionFormat = stringResource(R.string.annotations_tag_remove),
                    emptyText = stringResource(R.string.annotations_tags_empty),
                    testTagPrefix = "details-tag",
                )
                RatingRow(annotations.rating, annotations.onRating)
                DescriptionField(annotations.description, annotations.onDescription)
                annotations.onWriteToFile?.let { write ->
                    TextButton(onClick = write, modifier = Modifier.testTag("details-write-xmp")) {
                        Text(stringResource(R.string.annotations_write_xmp))
                    }
                }
            }
        }
    }
}

/** Five stars; tapping the star that is already the rating clears it. */
@Composable
internal fun RatingRow(rating: Int, onRating: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.annotations_rating),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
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
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}

/** The description; saved when the field loses focus, after a pause in typing, and when the item changes. */
@Composable
private fun DescriptionField(stored: String, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(stored) }
    var focused by remember { mutableStateOf(false) }
    val currentStored by rememberUpdatedState(stored)
    val currentText by rememberUpdatedState(text)
    val save by rememberUpdatedState(onSave)
    // A stored value that changed elsewhere (undo, another edit) replaces the text unless it is being typed.
    LaunchedEffect(stored) { if (!focused && text != stored) text = stored }
    LaunchedEffect(text) {
        if (text != currentStored) {
            delay(DescriptionSaveDelayMillis)
            save(text)
        }
    }
    DisposableEffect(Unit) { onDispose { if (currentText != currentStored) save(currentText) } }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(stringResource(R.string.annotations_description)) },
        placeholder = { Text(stringResource(R.string.annotations_description_hint)) },
        minLines = 2,
        maxLines = 6,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("details-description")
            .onFocusChanged { state ->
                if (focused && !state.isFocused && text != currentStored) save(text)
                focused = state.isFocused
            },
    )
}
