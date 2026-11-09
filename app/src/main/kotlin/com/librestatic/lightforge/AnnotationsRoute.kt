package com.librestatic.lightforge

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.details.DetailsAnnotations
import com.librestatic.lightforge.feature.photos.R as PhotosR
import com.librestatic.lightforge.feature.photos.TagsRatingSheet

/**
 * The batch "Tags and rating" sheet and its result snackbar with Undo, wired to [controller]. One call from
 * ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun AnnotationsHost(controller: AnnotationsController, snackbarHostState: SnackbarHostState) {
    val sheet by controller.sheet.collectAsState()
    val outcome by controller.outcome.collectAsState()
    val suggestions by controller.tagSuggestions.collectAsState()
    sheet?.let { state ->
        TagsRatingSheet(
            count = state.keys.size,
            existingTags = state.existingTags,
            suggestions = suggestions,
            onApply = controller::apply,
            onDismiss = controller::dismissSheet,
            onWriteToFiles = controller::writeSheetToFiles,
        )
    }
    val shown = outcome ?: return
    val message = if (shown.changed == 0) {
        stringResource(PhotosR.string.tags_rating_result_none)
    } else {
        val plural = if (shown.kind == AnnotationsOutcomeKind.Undone) PhotosR.plurals.tags_rating_result_restored else PhotosR.plurals.tags_rating_result_changed
        pluralStringResource(plural, shown.changed, shown.changed)
    }
    val undoLabel = stringResource(PhotosR.string.tags_rating_undo)
    LaunchedEffect(shown.id) {
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (shown.canUndo) undoLabel else null,
            duration = SnackbarDuration.Long,
        )
        controller.consumeOutcome(shown.id)
        if (result == SnackbarResult.ActionPerformed) controller.undo(shown.id)
    }
}

/** The Details panel's tags, rating and description of [key], or null until they are read. */
@Composable
internal fun rememberDetailsAnnotations(controller: AnnotationsController, key: MediaKey): DetailsAnnotations? {
    val stored by remember(key) { controller.observeItem(key) }.collectAsState(initial = null)
    val suggestions by controller.tagSuggestions.collectAsState()
    val item = stored ?: return null
    return DetailsAnnotations(
        itemId = "${key.volumeName}/${key.mediaStoreId}",
        tags = item.tags,
        rating = item.rating,
        description = item.description,
        availableTags = suggestions,
        onAddTag = { controller.addTag(key, it) },
        onRemoveTag = { controller.removeTag(key, it) },
        onRating = { controller.setRating(key, it) },
        onDescription = { controller.setDescription(key, it) },
        onWriteToFile = { controller.writeToFile(key) },
    )
}
