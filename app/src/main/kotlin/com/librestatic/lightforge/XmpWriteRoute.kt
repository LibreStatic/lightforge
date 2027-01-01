package com.librestatic.lightforge

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.feature.photos.R as PhotosR

/**
 * The "write to file (XMP)" surfaces, wired to [controller]: the consent dialog shown before any file is
 * touched, a progress dialog with Cancel and the result snackbar with Undo. One call from
 * ProductionGalleryApp, whose method is near the JVM size limit.
 */
@Composable
internal fun XmpWriteHost(controller: XmpWriteController, snackbarHostState: SnackbarHostState) {
    val confirm by controller.confirm.collectAsState()
    val progress by controller.progress.collectAsState()
    val outcome by controller.outcome.collectAsState()
    confirm?.let { state ->
        XmpConsentDialog(state.eligible.size, state.skipped, controller::confirmWrite, controller::dismissConfirm)
    }
    progress?.let { current ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(if (current.undo) PhotosR.string.xmp_undo_progress_title else PhotosR.string.xmp_progress_title)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { if (current.total == 0) 0f else current.done.toFloat() / current.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(stringResource(PhotosR.string.xmp_progress, current.done, current.total), modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = controller::cancel) { Text(stringResource(PhotosR.string.xmp_cancel)) } },
        )
    }
    val shown = outcome ?: return
    val message = xmpOutcomeMessage(shown)
    val undoLabel = stringResource(PhotosR.string.xmp_undo)
    LaunchedEffect(shown.id) {
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (shown.undoBatchId != null) undoLabel else null,
            duration = SnackbarDuration.Long,
        )
        controller.consumeOutcome(shown.id)
        if (result == SnackbarResult.ActionPerformed) shown.undoBatchId?.let(controller::undo)
    }
}

/** The explicit consent: what will be rewritten, and that other XMP properties are kept. */
@Composable
internal fun XmpConsentDialog(files: Int, skipped: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(PhotosR.string.xmp_confirm_title)) },
        text = {
            Column {
                Text(pluralStringResource(PhotosR.plurals.xmp_confirm_body, files, files))
                if (skipped > 0) {
                    Text(pluralStringResource(PhotosR.plurals.xmp_confirm_skipped, skipped, skipped), modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("xmp-confirm")) { Text(stringResource(PhotosR.string.xmp_confirm_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(PhotosR.string.xmp_cancel)) } },
    )
}

@Composable
private fun xmpOutcomeMessage(outcome: XmpOutcome): String {
    val parts = buildList {
        val label = if (outcome.kind == XmpOutcomeKind.Undone) PhotosR.plurals.xmp_result_restored else PhotosR.plurals.xmp_result_written
        if (outcome.changed > 0) add(pluralStringResource(label, outcome.changed, outcome.changed))
        if (outcome.skippedFormat > 0) add(stringResource(PhotosR.string.xmp_result_skipped, outcome.skippedFormat))
        if (outcome.failed > 0) add(stringResource(PhotosR.string.xmp_result_failed, outcome.failed))
    }
    return if (parts.isEmpty()) stringResource(PhotosR.string.xmp_result_none) else parts.joinToString(". ")
}
