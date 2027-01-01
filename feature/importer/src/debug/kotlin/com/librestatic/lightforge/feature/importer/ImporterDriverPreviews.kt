package com.librestatic.lightforge.feature.importer

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings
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
    // A long name next to short ones, to compare the height of the tiles.
    out += SourceItem("Holiday in Bariloche with the whole family and both dogs, second day.JPG", 5_100_000, at(days[0], 17), "image/jpeg", "long1")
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
    deleteAfter: Boolean = false,
): ImportPickerUiState.Ready {
    val tiles = fakeTiles()
    return ImportPickerUiState.Ready(
        deviceLabel = DEVICE,
        tiles = tiles,
        selectedKeys = preselectedKeys(tiles),
        options = ImportOptions.default(DEVICE).copy(deleteAfterImport = deleteAfter),
        showOptions = showOptions,
    )
}

private val fakeThumbnails: ImportThumbnailLoader = { item, _ ->
    val colors = listOf(
        Color(0xFF6D8EA0), Color(0xFFB08968), Color(0xFF7A9E7E), Color(0xFF9C7BB0),
        Color(0xFFC2706B), Color(0xFF5E7C99), Color(0xFFD4B483), Color(0xFF4F6D6A),
    )
    val bitmap = ImageBitmap(64, 64)
    Canvas(bitmap).drawRect(0f, 0f, 64f, 64f, Paint().apply { color = colors[(item.handle.hashCode() and 0x7fffffff) % colors.size] })
    bitmap
}

@Composable
private fun Frame(initialDetails: Boolean = false, columns: Int? = null, content: @Composable () -> Unit) {
    var details by remember { mutableStateOf(initialDetails) }
    LightforgeTheme {
        CompositionLocalProvider(
            LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = details, preferredColumns = columns),
            LocalMediaTileDetailsChange provides { details = it },
        ) { Surface(Modifier.fillMaxSize()) { content() } }
    }
}

/** Working picker: toggling, select all/none, "Show details" and the options sheet all react. */
@Preview
@Composable
fun ImportPickerPreview() = WorkingPicker(details = false)

/** The same picker in the detailed view: name and size below each picture, in equal cards. */
@Preview
@Composable
fun ImportPickerDetailsPreview() = WorkingPicker(details = true)

/** The most columns a phone can have: the badges take their short form. */
@Preview
@Composable
fun ImportPickerManyColumnsPreview() = WorkingPicker(details = false, columns = 7)

@Composable
private fun WorkingPicker(details: Boolean, columns: Int? = null) {
    var state by remember { mutableStateOf(readyState()) }
    Frame(details, columns) {
        ImportPickerContent(
            state = state,
            thumbnail = fakeThumbnails,
            actions = ImportPickerActions(
                onToggle = { t -> state = state.copy(selectedKeys = toggleSelection(state.tiles, state.selectedKeys, t.key)) },
                onToggleAll = { group -> state = state.copy(selectedKeys = toggleGroup(group, state.selectedKeys)) },
                onSelectNone = { state = state.copy(selectedKeys = emptySet()) },
                onOpenOptions = { state = state.copy(showOptions = true) },
                onDismissOptions = { state = state.copy(showOptions = false) },
                onApplyOptions = { state = state.copy(options = it, showOptions = false) },
            ),
        )
    }
}

@Composable
private fun Static(state: ImportPickerUiState) =
    Frame { ImportPickerContent(state, ImportPickerActions(), fakeThumbnails) }

/** No picture of the device can be read. */
@Preview
@Composable
fun ImportPickerBrokenPreview() = Frame { ImportPickerContent(readyState(), ImportPickerActions(), { _, _ -> null }) }

/** Neither the picture being copied nor the copied ones can be read. */
@Preview
@Composable
fun ImportProgressBrokenPreview() = Frame {
    ImportProgressContent(running(), { _, _ -> null }, onCancel = {}, onDone = {}, onRetry = {}, onViewPhotos = {}, reachable = true)
}

/** Photos and videos not listed yet. */
@Preview
@Composable
fun ImportPickerLoadingPreview() = Static(ImportPickerUiState.Loading(DEVICE))

/** The device has nothing to import. */
@Preview
@Composable
fun ImportPickerEmptyPreview() = Static(ImportPickerUiState.Empty(DEVICE))

/** A camera has no folders to try, so the message is alone. */
@Preview
@Composable
fun ImportPickerEmptyCameraPreview() = Static(ImportPickerUiState.Empty(DEVICE, isCamera = true))

/** The device went away: message and Retry centered. */
@Preview
@Composable
fun ImportPickerDisconnectedPreview() = Static(ImportPickerUiState.Disconnected(DEVICE))

/** Options sheet open over the picker. */
@Preview
@Composable
fun ImportOptionsSheetPreview() = Static(readyState(showOptions = true, deleteAfter = false))

/** The picker with "delete from the device" on: the warning above the button. */
@Preview
@Composable
fun ImportPickerDeletePreview() = Static(readyState(deleteAfter = true))

private val run = ImportRun(
    DEVICE, "Imported/Pixel 8", total = 100, before = 40,
    recent = (1..6).map { ImportedMedia("m$it", isVideo = it == 5) },
)

private val fakeImported: ImportedThumbnailLoader = { media, _ ->
    fakeThumbnails(SourceItem("a", 1, 1, "image/jpeg", media.uri + "x"), 1)
}

private fun running() = ImportProgressUiState.Running(
    run,
    ImportProgress(done = 15, total = 60, currentName = "IMG_1008.JPG", bytesCopied = 31_000_000, totalBytes = 94_000_000),
    ImportCurrent("IMG_1008.JPG", false, null),
    millisLeft = 150_000,
)

@Composable
private fun Progress(state: ImportProgressUiState, reachable: Boolean = true) = Frame {
    ImportProgressContent(state, fakeImported, onCancel = {}, onDone = {}, onRetry = {}, onViewPhotos = {}, reachable = reachable)
}

@Preview
@Composable
fun ImportProgressRunningPreview() = Progress(running())

@Preview
@Composable
fun ImportProgressCompletedPreview() =
    Progress(ImportProgressUiState.Finished(run, ImportResult.Completed(imported = 60, failed = emptyList(), deletedFromSource = 60)))

/** Some files could not be copied. */
@Preview
@Composable
fun ImportProgressFailedPreview() = Progress(
    ImportProgressUiState.Finished(run, ImportResult.Completed(imported = 58, failed = listOf("IMG_1011.MP4", "DSC_0420.ARW"), deletedFromSource = 0)),
)

/** Unplugged: Resume waits for the device. */
@Preview
@Composable
fun ImportProgressSourceLostPreview() =
    Progress(ImportProgressUiState.Finished(run, ImportResult.SourceLost(imported = 84, remaining = 16)), reachable = false)

/** The device is back. */
@Preview
@Composable
fun ImportProgressSourceBackPreview() =
    Progress(ImportProgressUiState.Finished(run, ImportResult.SourceLost(imported = 84, remaining = 16)))

@Preview
@Composable
fun ImportProgressNoSpacePreview() = Progress(
    ImportProgressUiState.Finished(
        run,
        ImportResult.NotEnoughSpace(
            imported = 44, itemName = "VID_2031.MP4", required = 240_000_000, available = 310_000_000, remaining = 16, remainingBytes = 900_000_000,
        ),
    ),
)

@Composable
private fun Source(state: ImportSourceUiState) =
    Frame { ImportSourceContent(state, onSelectDevice = {}, onChooseFolder = {}, onRetry = {}, onBack = {}) }

/** Nothing attached: how to start. */
@Preview
@Composable
fun ImportSourceEmptyPreview() = Source(ImportSourceUiState())

/** A camera and a drive. */
@Preview
@Composable
fun ImportSourceDevicesPreview() = Source(
    ImportSourceUiState(
        listOf(
            ImportDeviceUi("/dev/bus/usb/001/002", "Sony ILCE-7M4"),
            ImportDeviceUi("volume:1", "Kingston USB drive", ImportDeviceKind.UsbDrive, allowed = true),
        ),
    ),
)

/** The camera did not let the app in. */
@Preview
@Composable
fun ImportSourceProblemPreview() =
    Source(ImportSourceUiState(problem = ImportSourceProblem.PermissionDenied, problemLabel = "Sony ILCE-7M4"))
