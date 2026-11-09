package com.librestatic.lightforge.feature.folders

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.mediastore.RenamePatternError
import com.librestatic.lightforge.core.mediastore.RenameStatus

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state to the
// real sheet body (rendered inline: the modal container needs a window). Editing the pattern only
// updates the text, the fake preview rows stay as they are.

private val sampleRows = listOf(
    BatchRenamePreviewRow("IMG_0001.jpg", "20261105_001.jpg", RenameStatus.Renamed),
    BatchRenamePreviewRow("IMG_0002.jpg", "20261105_002.jpg", RenameStatus.Renamed),
    BatchRenamePreviewRow("IMG_0003.jpg", "20261105_003.jpg", RenameStatus.Renamed),
    BatchRenamePreviewRow("20261105_004.jpg", "20261105_004.jpg", RenameStatus.Unchanged),
    BatchRenamePreviewRow("VID_0005.mp4", "20261106_005.mp4", RenameStatus.Renamed),
    BatchRenamePreviewRow("IMG_0006.jpg", "20261106_006 (2).jpg", RenameStatus.RenamedWithSuffix),
    BatchRenamePreviewRow("IMG_0007.jpg", "", RenameStatus.Invalid),
    BatchRenamePreviewRow("IMG_0008.heic", "20261107_008.heic", RenameStatus.Renamed),
)

/** Valid pattern with renamed, suffixed, unchanged and invalid rows. */
@Composable
fun BatchRenamePreview() = Frame(
    BatchRenameSheetState("{date}_{n:3}", null, sampleRows, count = 6, sidecarsRenamed = false),
)

/** Unclosed brace: error text, Apply disabled. */
@Composable
fun BatchRenameErrorPreview() = Frame(
    BatchRenameSheetState("{date}_{n:3", RenamePatternError.UnclosedBrace, emptyList(), count = 0, sidecarsRenamed = true),
)

@Composable
private fun Frame(initial: BatchRenameSheetState) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            var state by remember { mutableStateOf(initial) }
            BatchRenameSheetContent(
                state = state,
                onPatternChange = { state = state.copy(pattern = it) },
                onApply = {},
                onCancelWork = {},
            )
        }
    }
}

/** Only the rows that need attention: a number added to avoid a clash, an invalid name, an unchanged file. */
@Composable
fun BatchRenameIssuesPreview() = Frame(
    BatchRenameSheetState(
        "{name}", null,
        listOf(
            BatchRenamePreviewRow("IMG_0006.jpg", "20261106_006 (2).jpg", RenameStatus.RenamedWithSuffix),
            BatchRenamePreviewRow("IMG_0007.jpg", "", RenameStatus.Invalid),
            BatchRenamePreviewRow("20261105_004.jpg", "20261105_004.jpg", RenameStatus.Unchanged),
        ),
        count = 1, sidecarsRenamed = true,
    ),
)

/** The viewer's rename dialog with its pattern shortcut. */
@Composable
fun RenameFileDialogPreview() = LightforgeTheme {
    RenameFileDialog(
        title = "Rename", fieldLabel = "File name", value = "IMG_20261105_123456.jpg", onValueChange = {},
        confirmLabel = "Rename", confirmEnabled = true, onConfirm = {},
        usePatternLabel = "Use a pattern", onUsePattern = {},
        cancelLabel = "Cancel", onDismiss = {},
    )
}
