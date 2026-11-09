package com.librestatic.lightforge

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.feature.folders.BatchRenamePreviewRow
import com.librestatic.lightforge.feature.folders.BatchRenameSheet
import com.librestatic.lightforge.feature.folders.BatchRenameSheetState

/**
 * The batch rename surfaces: the pattern sheet, the Undo snackbar and the summary of what failed.
 * Kept out of ProductionGalleryApp, whose method is at the JVM size limit.
 */
@Composable
internal fun BatchRenameRoute(viewModel: GalleryViewModel, snackbarHostState: SnackbarHostState) {
    val controller = viewModel.batchRename
    val draft by controller.draft.collectAsState()
    val progress by controller.progress.collectAsState()

    draft?.let { current ->
        val working = progress as? BatchRenameProgress.Working
        BatchRenameSheet(
            state = BatchRenameSheetState(
                pattern = current.pattern,
                patternError = current.patternError,
                rows = current.plan.map { BatchRenamePreviewRow(it.oldName, it.newName, it.status) },
                count = current.changing,
                sidecarsRenamed = controller.advancedActive,
                working = working != null,
                progressDone = working?.done ?: 0,
                progressTotal = working?.total ?: 0,
            ),
            onPatternChange = controller::updatePattern,
            onApply = { viewModel.applyBatchRename() },
            onCancelWork = controller::cancel,
            onDismiss = controller::dismiss,
        )
    }

    val recovery by controller.recovery.collectAsState()
    recovery?.takeIf { progress is BatchRenameProgress.Idle }?.let { plan ->
        AlertDialog(
            onDismissRequest = controller::postponeRecovery,
            title = { Text(stringResource(R.string.batch_rename_recovery_title)) },
            text = { Text(stringResource(R.string.batch_rename_recovery_body, plan.renamed, plan.parked.size)) },
            confirmButton = {
                if (plan.parked.isNotEmpty()) {
                    TextButton(onClick = { viewModel.resolveBatchRecovery(undoRenamed = false) }) {
                        Text(stringResource(R.string.batch_rename_recovery_restore))
                    }
                } else {
                    TextButton(onClick = controller::keepInterrupted) { Text(stringResource(R.string.batch_rename_recovery_keep)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveBatchRecovery(undoRenamed = true) }) {
                    Text(stringResource(R.string.batch_rename_recovery_undo))
                }
            },
        )
    }

    val summary = (progress as? BatchRenameProgress.Finished)?.summary ?: return
    val undo by rememberUpdatedState { viewModel.applyBatchRename(undo = true) }
    val needsDialog = summary.failed > 0 || (summary.cancelled && summary.renamed > 0)
    val message = if (summary.isUndo) {
        stringResource(R.string.batch_rename_summary_undone, summary.renamed)
    } else {
        pluralStringResource(R.plurals.batch_rename_done, summary.renamed, summary.renamed)
    }
    val undoLabel = stringResource(R.string.batch_rename_undo)
    if (needsDialog) {
        val body = when {
            summary.failed > 0 -> stringResource(R.string.batch_rename_summary_failed, summary.renamed, summary.failed)
            else -> stringResource(R.string.batch_rename_summary_cancelled, summary.renamed)
        }
        AlertDialog(
            onDismissRequest = controller::consumeFinished,
            title = { Text(stringResource(R.string.batch_rename_summary_title)) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = controller::consumeFinished) { Text(stringResource(R.string.batch_rename_ok)) }
            },
            dismissButton = if (summary.renamed > 0 && !summary.isUndo) ({
                TextButton(onClick = { controller.consumeFinished(); undo() }) { Text(undoLabel) }
            }) else null,
        )
    } else {
        LaunchedEffect(summary.batchId, summary.isUndo) {
            if (summary.renamed == 0) {
                controller.consumeFinished()
                return@LaunchedEffect
            }
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = undoLabel.takeUnless { summary.isUndo },
                duration = SnackbarDuration.Long,
            )
            controller.consumeFinished()
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
}
