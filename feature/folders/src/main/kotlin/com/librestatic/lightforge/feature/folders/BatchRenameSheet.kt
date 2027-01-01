package com.librestatic.lightforge.feature.folders

import androidx.compose.foundation.lazy.rememberLazyListState
import com.librestatic.lightforge.core.designsystem.sidewaysFade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.mediastore.RenamePatternError
import com.librestatic.lightforge.core.mediastore.RenameStatus

data class BatchRenamePreviewRow(val oldName: String, val newName: String, val status: RenameStatus)

data class BatchRenameSheetState(
    val pattern: String,
    val patternError: RenamePatternError?,
    val rows: List<BatchRenamePreviewRow>,
    /** Files that will actually change: renamed plus renamed with a number suffix. */
    val count: Int,
    /** Advanced mode: sidecar files follow their media; otherwise they stay untouched. */
    val sidecarsRenamed: Boolean,
    val working: Boolean = false,
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
)

private val TokenChips = listOf("{date}", "{time}", "{n:3}", "{name}", "{album}", "{date:yyyy-MM-dd}")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchRenameSheet(
    state: BatchRenameSheetState,
    onPatternChange: (String) -> Unit,
    onApply: () -> Unit,
    onCancelWork: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        BatchRenameSheetContent(state, onPatternChange, onApply, onCancelWork)
    }
}

/** The sheet body, separate from the modal container so previews can render it inline. */
@Composable
internal fun BatchRenameSheetContent(
    state: BatchRenameSheetState,
    onPatternChange: (String) -> Unit,
    onApply: () -> Unit,
    onCancelWork: () -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(state.pattern, TextRange(state.pattern.length))) }
    // Keep the cursor-aware value in step with text changed from outside.
    if (field.text != state.pattern) field = TextFieldValue(state.pattern, TextRange(state.pattern.length))

    fun edit(value: TextFieldValue) {
        field = value
        onPatternChange(value.text)
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.batch_rename_title), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = field,
            onValueChange = ::edit,
            modifier = Modifier.fillMaxWidth().testTag("batch-rename-pattern"),
            label = { Text(stringResource(R.string.batch_rename_pattern_label)) },
            singleLine = true,
            enabled = !state.working,
            isError = state.patternError != null,
            supportingText = {
                Text(
                    state.patternError?.let { stringResource(it.messageRes()) }
                        ?: stringResource(R.string.batch_rename_hint),
                )
            },
        )
        val rowState = rememberLazyListState()
        LazyRow(Modifier.sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(TokenChips) { token ->
                AssistChip(
                    onClick = {
                        val sel = field.selection
                        val text = field.text.replaceRange(sel.min, sel.max, token)
                        edit(TextFieldValue(text, TextRange(sel.min + token.length)))
                    },
                    label = { Text(token) },
                    enabled = !state.working,
                    modifier = Modifier.testTag("batch-rename-chip-$token"),
                )
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 280.dp).testTag("batch-rename-preview"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.rows) { PreviewRow(it) }
        }
        Text(
            stringResource(
                if (state.sidecarsRenamed) R.string.batch_rename_sidecars_renamed else R.string.batch_rename_sidecars_untouched,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.working) {
            val progress = if (state.progressTotal > 0) state.progressDone.toFloat() / state.progressTotal else 0f
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.batch_rename_progress, state.progressDone, state.progressTotal),
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            OutlinedButton(onClick = onCancelWork, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.batch_rename_cancel))
            }
        } else {
            Button(
                onClick = onApply,
                enabled = state.patternError == null && state.count > 0,
                modifier = Modifier.fillMaxWidth().testTag("batch-rename-apply"),
            ) {
                Text(pluralStringResource(R.plurals.batch_rename_apply, state.count, state.count))
            }
        }
    }
}

@Composable
private fun PreviewRow(row: BatchRenamePreviewRow) {
    val scheme = MaterialTheme.colorScheme
    val container = when (row.status) {
        RenameStatus.RenamedWithSuffix -> scheme.tertiaryContainer
        RenameStatus.Invalid -> scheme.errorContainer
        else -> scheme.surfaceContainerHigh
    }
    val content = when (row.status) {
        RenameStatus.RenamedWithSuffix -> scheme.onTertiaryContainer
        RenameStatus.Invalid -> scheme.onErrorContainer
        RenameStatus.Unchanged -> scheme.onSurfaceVariant
        else -> scheme.onSurface
    }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                row.oldName,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("→", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (row.status == RenameStatus.Invalid) stringResource(R.string.batch_rename_status_invalid) else row.newName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            when (row.status) {
                RenameStatus.RenamedWithSuffix ->
                    Text(stringResource(R.string.batch_rename_status_suffix), style = MaterialTheme.typography.labelSmall)
                RenameStatus.Unchanged ->
                    Text(stringResource(R.string.batch_rename_status_unchanged), style = MaterialTheme.typography.labelSmall)
                else -> Unit
            }
        }
    }
}

private fun RenamePatternError.messageRes(): Int = when (this) {
    RenamePatternError.UnclosedBrace -> R.string.batch_rename_error_unclosedbrace
    RenamePatternError.UnmatchedClosingBrace -> R.string.batch_rename_error_unmatchedclosingbrace
    RenamePatternError.UnknownToken -> R.string.batch_rename_error_unknowntoken
    RenamePatternError.BadDateFormat -> R.string.batch_rename_error_baddateformat
    RenamePatternError.BadSequence -> R.string.batch_rename_error_badsequence
}
