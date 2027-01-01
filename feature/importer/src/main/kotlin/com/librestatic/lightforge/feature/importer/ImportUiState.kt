package com.librestatic.lightforge.feature.importer

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

@Immutable
sealed interface ImportPickerUiState {
    val deviceLabel: String

    /** Listing the source. */
    data class Loading(override val deviceLabel: String) : ImportPickerUiState

    /** The source answered with no photos or videos. */
    data class Empty(override val deviceLabel: String, val isCamera: Boolean = false) : ImportPickerUiState

    /** The device went away (or listing failed); Retry lists again. */
    data class Disconnected(override val deviceLabel: String) : ImportPickerUiState

    data class Ready(
        override val deviceLabel: String,
        val tiles: List<ImportTile>,
        val selectedKeys: Set<String>,
        val options: ImportOptions = ImportOptions.default(deviceLabel),
        val showOptions: Boolean = false,
    ) : ImportPickerUiState {
        // Counted in files, like the import itself: a RAW and its JPEG are two.
        val newCount: Int by lazy { tiles.filter { !it.alreadyImported }.sumOf { it.items.size } }
        val importedCount: Int by lazy { tiles.filter { it.alreadyImported }.sumOf { it.items.size } }
        private val selectedTiles by lazy { tiles.filter { it.key in selectedKeys && !it.alreadyImported } }
        val selectedCount: Int by lazy { selectedTiles.sumOf { it.items.size } }
        val selectedBytes: Long by lazy { selectedTiles.sumOf { tile -> tile.items.sumOf { it.sizeBytes.coerceAtLeast(0) } } }
    }
}

@Immutable
data class ImportPickerActions(
    val onToggle: (ImportTile) -> Unit = {},
    /** Chooses every new photo of [tiles], or none of them when all were chosen. */
    val onToggleAll: (tiles: List<ImportTile>) -> Unit = {},
    val onSelectNone: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onOpenOptions: () -> Unit = {},
    val onDismissOptions: () -> Unit = {},
    val onApplyOptions: (ImportOptions) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onChooseFolder: () -> Unit = {},
    val onBack: () -> Unit = {},
)

/** A photo or video that is already on the phone. [uri] is opaque to the screens. */
@Immutable
data class ImportedMedia(val uri: String, val isVideo: Boolean)

/** What stays the same during an import and all its retries. Everything is counted in files. */
@Immutable
data class ImportRun(
    val deviceLabel: String,
    /** Folder under Pictures and Movies. */
    val destination: String,
    val total: Int,
    /** Copied by earlier runs of this same import, before it was resumed. */
    val before: Int = 0,
    /** The newest ones on the phone, newest first. */
    val recent: List<ImportedMedia> = emptyList(),
)

@Immutable
sealed interface ImportProgressUiState {
    val run: ImportRun

    data class Running(
        override val run: ImportRun,
        val progress: ImportProgress,
        val current: ImportCurrent? = null,
        val millisLeft: Long? = null,
    ) : ImportProgressUiState {
        /** On the phone and checked, counting earlier runs. */
        val copied: Int get() = (run.before + progress.done - progress.failed).coerceIn(0, run.total)
    }

    data class Finished(override val run: ImportRun, val result: ImportResult) : ImportProgressUiState {
        val copied: Int
            get() = when (result) {
                is ImportResult.Completed -> run.before + result.imported
                // These two are settled over the whole import.
                is ImportResult.SourceLost -> result.imported
                is ImportResult.NotEnoughSpace -> run.total - result.remaining
            }.coerceIn(0, run.total)
    }
}

/** The file being copied. */
@Immutable
data class ImportCurrent(val name: String, val isVideo: Boolean, val picture: ImageBitmap?)

/** How long the rest takes at the speed so far; null while there is too little to tell. */
fun importMillisLeft(elapsedMillis: Long, bytesCopied: Long, totalBytes: Long): Long? =
    if (elapsedMillis < 5_000 || bytesCopied <= 0 || totalBytes <= bytesCopied) null
    else (elapsedMillis.toDouble() / bytesCopied * (totalBytes - bytesCopied)).toLong()
