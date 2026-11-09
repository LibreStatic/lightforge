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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.feature.photos.DateEditSheet
import com.librestatic.lightforge.feature.photos.R as PhotosR
import java.time.ZoneId

/**
 * The batch date edit surfaces, wired to [controller]: the sheet, a small progress dialog with Cancel while
 * files are written, and the result snackbar with Undo. One call from ProductionGalleryApp, whose method is
 * near the JVM size limit.
 */
@Composable
internal fun DateEditHost(controller: DateEditController, snackbarHostState: SnackbarHostState, locationAccessGate: LocationAccessGate) {
    LocationAccessLauncher(locationAccessGate)
    val sheet by controller.sheet.collectAsState()
    val progress by controller.progress.collectAsState()
    val outcome by controller.outcome.collectAsState()
    sheet?.let { state ->
        DateEditSheet(
            items = state.items,
            zone = remember { ZoneId.systemDefault() },
            onApply = controller::apply,
            onDismiss = controller::dismissSheet,
        )
    }
    progress?.let { current ->
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(stringResource(if (current.undo) PhotosR.string.date_edit_undo_progress_title else PhotosR.string.date_edit_progress_title))
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { if (current.total == 0) 0f else current.done.toFloat() / current.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(PhotosR.string.date_edit_progress, current.done, current.total),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = controller::cancel) { Text(stringResource(PhotosR.string.date_edit_cancel)) }
            },
        )
    }
    val shown = outcome ?: return
    val message = dateEditOutcomeMessage(shown)
    val undoLabel = stringResource(PhotosR.string.date_edit_undo)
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

@Composable
private fun dateEditOutcomeMessage(outcome: DateEditOutcome): String {
    val parts = buildList {
        val changedLabel = if (outcome.kind == DateEditOutcomeKind.Undone) PhotosR.string.date_edit_result_restored else PhotosR.string.date_edit_result_changed
        if (outcome.changed > 0) add(stringResource(changedLabel, outcome.changed))
        if (outcome.indexOnly > 0) add(stringResource(PhotosR.string.date_edit_result_index_only, outcome.indexOnly))
        if (outcome.unsupported > 0) add(stringResource(PhotosR.string.date_edit_result_unsupported, outcome.unsupported))
        if (outcome.readOnly > 0) add(stringResource(PhotosR.string.date_edit_result_read_only, outcome.readOnly))
        if (outcome.ioError > 0) add(stringResource(PhotosR.string.date_edit_result_io_error, outcome.ioError))
        if (outcome.locationAccess > 0) add(stringResource(PhotosR.string.date_edit_result_location_access, outcome.locationAccess))
        if (outcome.notChanged > 0) add(stringResource(PhotosR.string.date_edit_result_not_changed, outcome.notChanged))
    }
    return if (parts.isEmpty()) stringResource(PhotosR.string.date_edit_result_none) else parts.joinToString(". ")
}
