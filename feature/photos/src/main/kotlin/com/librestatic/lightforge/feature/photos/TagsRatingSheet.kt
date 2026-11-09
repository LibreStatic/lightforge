package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIconClose
import com.librestatic.lightforge.core.designsystem.GalleryIconStar
import com.librestatic.lightforge.core.designsystem.TagChipsEditor
import com.librestatic.lightforge.core.designsystem.tagKey

/**
 * Batch "Tags and rating" for [count] selected items: tags to add (with autocomplete from [suggestions]), tags to remove
 * (chosen among [existingTags], the union on the selected items) and a rating to set. [onApply] gets the request.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagsRatingSheet(
    count: Int,
    existingTags: List<String>,
    suggestions: List<String>,
    onApply: (TagsRatingRequest) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onWriteToFiles: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, modifier = modifier) {
        TagsRatingSheetContent(count, existingTags, suggestions, onApply, onDismiss, onWriteToFiles = onWriteToFiles)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsRatingSheetContent(
    count: Int,
    existingTags: List<String>,
    suggestions: List<String>,
    onApply: (TagsRatingRequest) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialAdd: List<String> = emptyList(),
    initialRemove: Set<String> = emptySet(),
    initialRating: Int? = null,
    /** Opens "write the stored tags and rating to the JPEG files (XMP)" for the same items. */
    onWriteToFiles: (() -> Unit)? = null,
) {
    val add = remember { mutableStateListOf<String>().apply { addAll(initialAdd) } }
    val remove = remember { mutableStateListOf<String>().apply { addAll(initialRemove) } }
    var rating by remember { mutableStateOf(initialRating) }
    val request = buildTagsRatingRequest(add, remove, rating)

    Column(modifier.fillMaxWidth().testTag("tags_rating")) {
        Text(
            pluralStringResource(R.plurals.tags_rating_title, count, count),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
        )
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Section(stringResource(R.string.tags_rating_add)) {
                TagChipsEditor(
                    tags = add,
                    available = suggestions,
                    onAdd = { add += it },
                    onRemove = { tag -> add.removeAll { tagKey(it) == tagKey(tag) } },
                    label = stringResource(R.string.tags_rating_add_hint),
                    addLabel = stringResource(R.string.tags_rating_add_action),
                    removeDescriptionFormat = stringResource(R.string.tags_rating_unqueue),
                    testTagPrefix = "tags_rating_add",
                )
            }
            Section(stringResource(R.string.tags_rating_remove)) {
                if (existingTags.isEmpty()) {
                    Text(
                        stringResource(R.string.tags_rating_remove_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        existingTags.forEach { tag ->
                            val selected = remove.any { tagKey(it) == tagKey(tag) }
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (selected) remove.removeAll { tagKey(it) == tagKey(tag) } else remove += tag
                                },
                                label = { Text(tag) },
                                leadingIcon = if (selected) {
                                    { Icon(GalleryIconClose, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                } else null,
                                modifier = Modifier.testTag("tags_rating_remove-$tag"),
                            )
                        }
                    }
                }
            }
            Section(stringResource(R.string.tags_rating_rating)) {
                RatingChoices(rating, onChange = { rating = it })
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            onWriteToFiles?.let { write ->
                TextButton(onClick = write, modifier = Modifier.weight(1f, fill = false).testTag("tags_rating_write_xmp")) {
                    Text(stringResource(R.string.tags_rating_write_xmp))
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("tags_rating_cancel")) {
                Text(stringResource(R.string.tags_rating_cancel))
            }
            Button(
                onClick = { onApply(request) },
                enabled = !request.isEmpty,
                modifier = Modifier.testTag("tags_rating_apply"),
            ) { Text(stringResource(R.string.tags_rating_apply)) }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

/** Unchanged, no rating, or one to five stars; exactly one is selected. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RatingChoices(rating: Int?, onChange: (Int?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(
            selected = rating == null,
            onClick = { onChange(null) },
            label = { Text(stringResource(R.string.tags_rating_keep)) },
            modifier = Modifier.testTag("tags_rating_keep"),
        )
        FilterChip(
            selected = rating == 0,
            onClick = { onChange(0) },
            label = { Text(stringResource(R.string.tags_rating_clear)) },
            modifier = Modifier.testTag("tags_rating_0"),
        )
        for (stars in 1..5) {
            val description = stringResource(R.string.tags_rating_stars, stars)
            FilterChip(
                selected = rating == stars,
                onClick = { onChange(stars) },
                label = { Text(stars.toString()) },
                leadingIcon = { Icon(GalleryIconStar, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("tags_rating_$stars").semantics { contentDescription = description },
            )
        }
    }
}
