package com.librestatic.lightforge

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.usb.UsbManager
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.librestatic.lightforge.feature.importer.FileImportLedgerStore
import com.librestatic.lightforge.feature.importer.ImportDeviceUi
import com.librestatic.lightforge.feature.importer.ImportLedger
import com.librestatic.lightforge.feature.importer.ImportPickerActions
import com.librestatic.lightforge.feature.importer.ImportPickerUiState
import com.librestatic.lightforge.feature.importer.ImportSource
import com.librestatic.lightforge.feature.importer.ImportSourceProblem
import com.librestatic.lightforge.feature.importer.ImportSourceUiState
import com.librestatic.lightforge.feature.importer.ImportDeviceKind
import com.librestatic.lightforge.feature.importer.ImportOptions
import com.librestatic.lightforge.feature.importer.SourceItem
import com.librestatic.lightforge.feature.importer.buildTiles
import com.librestatic.lightforge.feature.importer.preselectedKeys
import com.librestatic.lightforge.feature.importer.sanitizeDestination
import com.librestatic.lightforge.feature.importer.sanitizeDeviceLabel
import com.librestatic.lightforge.feature.importer.selectedItems
import com.librestatic.lightforge.feature.importer.toggleGroup
import com.librestatic.lightforge.feature.importer.toggleSelection
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class ImportStage { Source, Picker, Progress }

/** Decodes source thumbnails off the main thread; one device read at a time (MTP is not thread safe). */
internal class ImportThumbnails(private val source: ImportSource) {
    private class Loaded(val bitmap: ImageBitmap, val target: Int)

    // Bounded by memory, because with few columns each picture is several times larger.
    private val cache = object : LruCache<String, Loaded>(importThumbnailCacheBytes(Runtime.getRuntime().maxMemory())) {
        override fun sizeOf(key: String, value: Loaded) = value.bitmap.asAndroidBitmap().allocationByteCount
    }
    private val gate = Mutex()

    /** The picture of [item] for a tile of [sizePx]; one read for larger tiles also serves smaller ones. */
    suspend fun load(item: SourceItem, sizePx: Int): ImageBitmap? {
        val target = importThumbnailTarget(sizePx)
        cache.get(item.handle)?.takeIf { it.target >= target }?.let { return it.bitmap }
        val bytes = withContext(Dispatchers.IO) { gate.withLock { source.thumbnail(item, target) } } ?: return null
        val bitmap = withContext(Dispatchers.Default) { decode(bytes, target) } ?: return null
        cache.put(item.handle, Loaded(bitmap, target))
        return bitmap
    }

    companion object {
        fun decode(bytes: ByteArray, target: Int): ImageBitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }
    }
}

/**
 * The folder offered for a device. Its name is in the language of the phone, except where an earlier import already
 * made the English one.
 */
internal fun defaultDestination(context: Context, label: String): String {
    val english = ImportOptions.default(label).destination
    val pictures = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
    if (java.io.File(pictures, english).isDirectory) return english
    val root = context.getString(com.librestatic.lightforge.feature.importer.R.string.importer_folder_root)
    return sanitizeDestination("$root/${sanitizeDeviceLabel(label)}", label)
}

/** Decode size for a tile of [sizePx], in steps so that a small change of width does not read the device again. */
internal fun importThumbnailTarget(sizePx: Int): Int = ((sizePx + 127) / 128 * 128).coerceIn(256, 512)

/** Memory for import pictures: an eighth of the heap, within limits that keep a screen of large tiles. */
internal fun importThumbnailCacheBytes(maxHeapBytes: Long): Int =
    (maxHeapBytes / 8).coerceIn(16L * 1024 * 1024, 64L * 1024 * 1024).toInt()

/**
 * Holds the import flow while its screen is shown: source choice, the open source and picker state, and
 * starting the worker. Compose state, so the stateless screens just read it.
 */
internal class ImportFlowController(private val context: Context, private val scope: CoroutineScope) {
    var stage by mutableStateOf(if (ImportRunStore.state.value != null) ImportStage.Progress else ImportStage.Source)
        private set
    var sourceState by mutableStateOf(ImportSourceUiState())
        private set
    var picker by mutableStateOf<ImportPickerUiState>(ImportPickerUiState.Loading(""))
        private set
    var thumbnails by mutableStateOf<ImportThumbnails?>(null)
        private set

    private var opened: OpenedImportSource? = null
    private var spec: ImportSourceSpec? = null
    private var job: Job? = null

    fun refreshDevices() {
        val usb = context.getSystemService(UsbManager::class.java)
        val cameras = ImportSources.cameras(context).map {
            ImportDeviceUi(it.deviceName, ImportSources.cameraLabel(it), allowed = usb?.hasPermission(it) == true)
        }
        sourceState = sourceState.copy(devices = cameras + ImportDrives.connected(context))
    }

    /** The camera that could not be opened, asked again. */
    fun retryDevice() {
        val label = sourceState.problemLabel
        refreshDevices()
        val device = sourceState.devices.firstOrNull { it.kind == ImportDeviceKind.Camera && it.label == label }
        if (device == null) clearProblem() else selectDevice(device)
    }

    fun clearProblem() {
        sourceState = sourceState.copy(problem = null)
    }

    fun selectDevice(device: ImportDeviceUi) {
        val usb = context.getSystemService(UsbManager::class.java) ?: return
        val usbDevice = usb.deviceList[device.id] ?: return refreshDevices()
        job?.cancel()
        job = scope.launch {
            sourceState = sourceState.copy(problem = null)
            if (!requestUsbPermission(context, usbDevice)) {
                sourceState = sourceState.copy(problem = ImportSourceProblem.PermissionDenied, problemLabel = device.label)
                return@launch
            }
            // The permission result changes what the serial number reveals, so build the spec afterwards.
            val camera = ImportSources.cameraSpec(usbDevice)
            open(camera, ImportSourceProblem.OpenFailed)
        }
    }

    fun chooseFolder(treeUri: android.net.Uri) {
        job?.cancel()
        job = scope.launch { open(ImportSources.folderSpec(context, treeUri), ImportSourceProblem.OpenFailed) }
    }

    private suspend fun open(source: ImportSourceSpec, failure: ImportSourceProblem) {
        closeSource()
        spec = source
        stage = ImportStage.Picker
        picker = ImportPickerUiState.Loading(source.label)
        try {
            val handle = withContext(Dispatchers.IO) { ImportSources.open(context, source) }
            opened = handle
            thumbnails = ImportThumbnails(handle.source)
            list(handle.source, source)
        } catch (_: IOException) {
            failOpen(source, failure)
        } catch (_: SecurityException) {
            failOpen(source, failure)
        }
    }

    private fun failOpen(source: ImportSourceSpec, failure: ImportSourceProblem) {
        if (source is ImportSourceSpec.Camera) {
            stage = ImportStage.Source
            sourceState = sourceState.copy(problem = failure, problemLabel = source.label)
        } else {
            picker = ImportPickerUiState.Disconnected(source.label)
        }
    }

    private suspend fun list(source: ImportSource, spec: ImportSourceSpec) {
        picker = ImportPickerUiState.Loading(spec.label)
        picker = try {
            val (items, ledger) = withContext(Dispatchers.IO) {
                source.list() to FileImportLedgerStore(ImportFiles.ledgerFile(context)).load()
            }
            val tiles = buildTiles(spec.id, items, ledger)
            when {
                tiles.isEmpty() -> ImportPickerUiState.Empty(spec.label, spec is ImportSourceSpec.Camera)
                else -> ImportPickerUiState.Ready(
                    spec.label, tiles, preselectedKeys(tiles), ImportOptions(defaultDestination(context, spec.label)),
                )
            }
        } catch (_: IOException) {
            ImportPickerUiState.Disconnected(spec.label)
        } catch (_: SecurityException) {
            ImportPickerUiState.Disconnected(spec.label)
        }
    }

    private fun retryListing() {
        val handle = opened
        val source = spec ?: return
        job?.cancel()
        job = scope.launch {
            if (handle == null) open(source, ImportSourceProblem.OpenFailed) else list(handle.source, source)
        }
    }

    private fun ready(change: (ImportPickerUiState.Ready) -> ImportPickerUiState.Ready) {
        (picker as? ImportPickerUiState.Ready)?.let { picker = change(it) }
    }

    val pickerActions = ImportPickerActions(
        onToggle = { tile -> ready { it.copy(selectedKeys = toggleSelection(it.tiles, it.selectedKeys, tile.key)) } },
        onToggleAll = { group -> ready { it.copy(selectedKeys = toggleGroup(group, it.selectedKeys)) } },
        onSelectNone = { ready { it.copy(selectedKeys = emptySet()) } },
        onImport = { (picker as? ImportPickerUiState.Ready)?.let(::startImport) },
        onOpenOptions = { ready { it.copy(showOptions = true) } },
        onDismissOptions = { ready { it.copy(showOptions = false) } },
        onApplyOptions = { options -> ready { it.copy(options = options, showOptions = false) } },
        onRetry = { retryListing() },
        onBack = { backToSource() },
    )

    private fun startImport(state: ImportPickerUiState.Ready) {
        val source = spec ?: return
        val items = selectedItems(state.tiles, state.selectedKeys)
        if (items.isEmpty()) return
        val request = ImportRequest(
            source = source,
            destination = sanitizeDestination(state.options.destination, source.label),
            deleteAfter = state.options.deleteAfterImport,
            keys = items.mapTo(LinkedHashSet()) { ImportLedger.keyOf(source.id, it) },
        )
        // The worker opens its own connection; a camera allows only one at a time.
        closeSource()
        GalleryImportWorker.enqueue(context, request)
        stage = ImportStage.Progress
    }

    /** Whether the device of an interrupted import can be read again. */
    suspend fun canResume(): Boolean = withContext(Dispatchers.IO) {
        when (val source = ImportFiles.readRequest(context)?.source) {
            null -> true
            is ImportSourceSpec.Camera -> ImportSources.attachedCamera(context, source) != null
            is ImportSourceSpec.Folder -> runCatching { ImportSources.open(context, source).use { it.source.isConnected() } }.getOrDefault(false)
        }
    }

    /** Progress screen Retry/Resume: the same request again; the ledger skips what already finished. */
    fun resume() {
        val request = ImportFiles.readRequest(context)
        if (request == null) {
            backToSource()
            return
        }
        stage = ImportStage.Progress
        job?.cancel()
        job = scope.launch {
            // A re-plugged camera needs the user's permission again, and the worker cannot ask for it.
            // When it is missing or refused the worker reports the source as lost.
            (request.source as? ImportSourceSpec.Camera)
                ?.let { ImportSources.attachedCamera(context, it) }
                ?.let { requestUsbPermission(context, it) }
            GalleryImportWorker.enqueue(context, request)
        }
    }

    fun cancelImport() {
        GalleryImportWorker.cancel(context)
        ImportRunStore.publish(null)
        spec?.let { reopen(it) } ?: backToSource()
    }

    private fun reopen(source: ImportSourceSpec) {
        job?.cancel()
        job = scope.launch { open(source, ImportSourceProblem.OpenFailed) }
    }

    fun backToSource() {
        job?.cancel()
        closeSource()
        spec = null
        stage = ImportStage.Source
        refreshDevices()
    }

    private fun closeSource() {
        opened?.close()
        opened = null
        thumbnails = null
    }

    fun dispose() {
        job?.cancel()
        closeSource()
    }
}
