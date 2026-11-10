package com.librestatic.lightforge.feature.importer

import androidx.compose.runtime.Immutable

@Immutable
sealed interface ImportPickerUiState {
    val deviceLabel: String

    /** Listing the source. */
    data class Loading(override val deviceLabel: String) : ImportPickerUiState

    /** The source answered with no photos or videos. */
    data class Empty(override val deviceLabel: String) : ImportPickerUiState

    /** The device went away (or listing failed); Retry lists again. */
    data class Disconnected(override val deviceLabel: String) : ImportPickerUiState

    data class Ready(
        override val deviceLabel: String,
        val tiles: List<ImportTile>,
        val selectedKeys: Set<String>,
        val options: ImportOptions = ImportOptions.default(deviceLabel),
        val showOptions: Boolean = false,
        val showDeleteConfirm: Boolean = false,
    ) : ImportPickerUiState {
        val newCount: Int get() = tiles.count { !it.alreadyImported }
        val selectedCount: Int get() = tiles.count { it.key in selectedKeys && !it.alreadyImported }
    }
}

@Immutable
data class ImportPickerActions(
    val onToggle: (ImportTile) -> Unit = {},
    val onSelectAll: () -> Unit = {},
    val onSelectNone: () -> Unit = {},
    /** Import tapped with nothing to confirm. */
    val onImport: () -> Unit = {},
    /** Import tapped while "delete from device" is on: the host shows the confirmation. */
    val onRequestDeleteConfirm: () -> Unit = {},
    val onDismissDeleteConfirm: () -> Unit = {},
    val onOpenOptions: () -> Unit = {},
    val onDismissOptions: () -> Unit = {},
    val onDestinationChange: (String) -> Unit = {},
    val onDeleteAfterChange: (Boolean) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onBack: () -> Unit = {},
)

@Immutable
sealed interface ImportProgressUiState {
    val deviceLabel: String

    data class Running(override val deviceLabel: String, val progress: ImportProgress) : ImportProgressUiState

    data class Finished(override val deviceLabel: String, val result: ImportResult) : ImportProgressUiState
}
