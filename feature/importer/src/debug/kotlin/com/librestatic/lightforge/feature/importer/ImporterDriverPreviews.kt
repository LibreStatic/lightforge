package com.librestatic.lightforge.feature.importer

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import java.time.LocalDate
import java.time.ZoneId

// Debug-only, zero-argument entry points for tools/compose-driver. They feed fake state into the real
// importer composables; thumbnails are flat tinted bitmaps and the picker keeps working state.

private const val DEVICE = "Pixel 8"

private fun at(day: LocalDate, hour: Int) =
    day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun fakeItems(): List<SourceItem> {
    val today = LocalDate.now()
    val days = listOf(today.minusDays(1), today.minusDays(3), today.minusDays(9))
    val out = mutableListOf<SourceItem>()
    var n = 0
    for ((d, day) in days.withIndex()) {
        for (i in 0 until 8) {
            n++
            val video = i == 6
            val name = "IMG_%04d.%s".format(1000 + n, if (video) "MP4" else "JPG")
            out += SourceItem(name, 4_000_000, at(day, 8 + i), if (video) "video/mp4" else "image/jpeg", "h$n")
        }
    }
    // A RAW+JPEG pair on the first day.
    out += SourceItem("DSC_0420.ARW", 24_000_000, at(days[0], 18), "image/x-sony-arw", "raw1")
    out += SourceItem("DSC_0420.JPG", 6_000_000, at(days[0], 18), "image/jpeg", "raw1j")
    return out
}

private fun fakeTiles(): List<ImportTile> {
    val items = fakeItems()
    // The oldest day was imported before.
    val ledger = items.filter { it.handle in setOf("h17", "h18", "h19", "h20", "h21", "h22") }
        .fold(ImportLedger()) { l, i -> l.markImported("pixel", i) }
    return buildTiles("pixel", items, ledger)
}

private fun readyState(
    showOptions: Boolean = false,
    showDeleteConfirm: Boolean = false,
    deleteAfter: Boolean = false,
): ImportPickerUiState.Ready {
    val tiles = fakeTiles()
    return ImportPickerUiState.Ready(
        deviceLabel = DEVICE,
        tiles = tiles,
        selectedKeys = preselectedKeys(tiles),
        options = ImportOptions.default(DEVICE).copy(deleteAfterImport = deleteAfter),
        showOptions = showOptions,
        showDeleteConfirm = showDeleteConfirm,
    )
}

private val fakeThumbnails: ImportThumbnailLoader = { item ->
    val colors = listOf(
        Color(0xFF6D8EA0), Color(0xFFB08968), Color(0xFF7A9E7E), Color(0xFF9C7BB0),
        Color(0xFFC2706B), Color(0xFF5E7C99), Color(0xFFD4B483), Color(0xFF4F6D6A),
    )
    val bitmap = ImageBitmap(64, 64)
    Canvas(bitmap).drawRect(0f, 0f, 64f, 64f, Paint().apply { color = colors[(item.handle.hashCode() and 0x7fffffff) % colors.size] })
    bitmap
}

@Composable
private fun Frame(content: @Composable () -> Unit) {
    LightforgeTheme { Surface(Modifier.fillMaxSize()) { content() } }
}

/** Working picker: toggling, select all/none and the options sheet all react. */
@Preview
@Composable
fun ImportPickerPreview() {
    var state by remember { mutableStateOf(readyState()) }
    Frame {
        ImportPickerContent(
            state = state,
            thumbnail = fakeThumbnails,
            actions = ImportPickerActions(
                onToggle = { t -> state = state.copy(selectedKeys = toggleSelection(state.tiles, state.selectedKeys, t.key)) },
                onSelectAll = { state = state.copy(selectedKeys = preselectedKeys(state.tiles)) },
                onSelectNone = { state = state.copy(selectedKeys = emptySet()) },
                onRequestDeleteConfirm = { state = state.copy(showDeleteConfirm = true) },
                onDismissDeleteConfirm = { state = state.copy(showDeleteConfirm = false) },
                onOpenOptions = { state = state.copy(showOptions = true) },
                onDismissOptions = { state = state.copy(showOptions = false) },
                onDestinationChange = { state = state.copy(options = state.options.copy(destination = it)) },
                onDeleteAfterChange = { state = state.copy(options = state.options.copy(deleteAfterImport = it)) },
                onImport = { state = state.copy(showDeleteConfirm = false) },
            ),
        )
    }
}

@Composable
private fun Static(state: ImportPickerUiState) =
    Frame { ImportPickerContent(state, ImportPickerActions(), fakeThumbnails) }

/** Photos and videos not listed yet. */
@Preview
@Composable
fun ImportPickerLoadingPreview() = Static(ImportPickerUiState.Loading(DEVICE))

/** The device has nothing to import. */
@Preview
@Composable
fun ImportPickerEmptyPreview() = Static(ImportPickerUiState.Empty(DEVICE))

/** The device went away: message and Retry centered. */
@Preview
@Composable
fun ImportPickerDisconnectedPreview() = Static(ImportPickerUiState.Disconnected(DEVICE))

/** Options sheet open over the picker. */
@Preview
@Composable
fun ImportOptionsSheetPreview() = Static(readyState(showOptions = true, deleteAfter = false))

/** Delete-after switch is on and Import was tapped: the confirmation dialog. */
@Preview
@Composable
fun ImportDeleteConfirmPreview() = Static(readyState(showDeleteConfirm = true, deleteAfter = true))

private fun running() = ImportProgressUiState.Running(
    DEVICE, ImportProgress(done = 7, total = 21, currentName = "IMG_1008.JPG", bytesCopied = 31_000_000, totalBytes = 94_000_000),
)

@Composable
private fun Progress(state: ImportProgressUiState) =
    Frame { ImportProgressContent(state, onCancel = {}, onDone = {}, onRetry = {}) }

@Preview
@Composable
fun ImportProgressRunningPreview() = Progress(running())

@Preview
@Composable
fun ImportProgressCompletedPreview() = Progress(
    ImportProgressUiState.Finished(DEVICE, ImportResult.Completed(imported = 19, failed = listOf("IMG_1011.MP4", "DSC_0420.ARW"), deletedFromSource = 17)),
)

@Preview
@Composable
fun ImportProgressSourceLostPreview() =
    Progress(ImportProgressUiState.Finished(DEVICE, ImportResult.SourceLost(imported = 7, remaining = 14)))

@Preview
@Composable
fun ImportProgressNoSpacePreview() = Progress(
    ImportProgressUiState.Finished(
        DEVICE, ImportResult.NotEnoughSpace(imported = 7, itemName = "VID_2031.MP4", required = 2_400_000_000, available = 310_000_000),
    ),
)

/** No camera attached: the explanation is centered and Choose folder is the top-bar action. */
@Preview
@Composable
fun ImportSourceEmptyPreview() =
    Frame { ImportSourceContent(ImportSourceUiState(), onSelectDevice = {}, onChooseFolder = {}, onBack = {}) }

/** Two attached devices, the first refused access earlier. */
@Preview
@Composable
fun ImportSourceDevicesPreview() = Frame {
    ImportSourceContent(
        ImportSourceUiState(
            devices = listOf(ImportDeviceUi("/dev/bus/usb/001/002", "Sony ILCE-7M4"), ImportDeviceUi("/dev/bus/usb/001/003", "Pixel 8")),
            problem = ImportSourceProblem.PermissionDenied,
        ),
        onSelectDevice = {}, onChooseFolder = {}, onBack = {},
    )
}
