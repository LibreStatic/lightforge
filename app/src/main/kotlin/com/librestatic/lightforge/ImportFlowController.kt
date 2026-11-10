package com.librestatic.lightforge

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.usb.UsbManager
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.librestatic.lightforge.feature.importer.FileImportLedgerStore
import com.librestatic.lightforge.feature.importer.ImportDeviceUi
import com.librestatic.lightforge.feature.importer.ImportLedger
import com.librestatic.lightforge.feature.importer.ImportPickerActions
import com.librestatic.lightforge.feature.importer.ImportPickerUiState
import com.librestatic.lightforge.feature.importer.ImportSource
import com.librestatic.lightforge.feature.importer.ImportSourceProblem
import com.librestatic.lightforge.feature.importer.ImportSourceUiState
import com.librestatic.lightforge.feature.importer.ImportTapOutcome
import com.librestatic.lightforge.feature.importer.SourceItem
import com.librestatic.lightforge.feature.importer.buildTiles
import com.librestatic.lightforge.feature.importer.importTapOutcome
import com.librestatic.lightforge.feature.importer.preselectedKeys
import com.librestatic.lightforge.feature.importer.sanitizeDestination
import com.librestatic.lightforge.feature.importer.selectedItems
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
    private val cache = LruCache<String, ImageBitmap>(CacheSize)
    private val gate = Mutex()

    suspend fun load(item: SourceItem): ImageBitmap? {
        cache.get(item.handle)?.let { return it }
        val bytes = withContext(Dispatchers.IO) { gate.withLock { source.thumbnail(item) } } ?: return null
        val bitmap = withContext(Dispatchers.Default) { decode(bytes) } ?: return null
        cache.put(item.handle, bitmap)
        return bitmap
    }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= Target && bounds.outHeight / (sample * 2) >= Target) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    }

    private companion object {
        const val CacheSize = 160
        const val Target = 256
    }
}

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
        val found = ImportSources.cameras(context).map(ImportSources::cameraSpec)
        sourceState = sourceState.copy(devices = found.map { ImportDeviceUi(it.usbName, it.label) })
    }

    fun selectDevice(device: ImportDeviceUi) {
        val usb = context.getSystemService(UsbManager::class.java) ?: return
        val usbDevice = usb.deviceList[device.id] ?: return refreshDevices()
        job?.cancel()
        job = scope.launch {
            sourceState = sourceState.copy(problem = null)
            if (!requestUsbPermission(context, usbDevice)) {
                sourceState = sourceState.copy(problem = ImportSourceProblem.PermissionDenied)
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
            sourceState = sourceState.copy(problem = failure)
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
                tiles.isEmpty() -> ImportPickerUiState.Empty(spec.label)
                else -> ImportPickerUiState.Ready(spec.label, tiles, preselectedKeys(tiles))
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
        onSelectAll = { ready { it.copy(selectedKeys = preselectedKeys(it.tiles)) } },
        onSelectNone = { ready { it.copy(selectedKeys = emptySet()) } },
        onImport = { requestImport() },
        onRequestDeleteConfirm = { ready { it.copy(showDeleteConfirm = true) } },
        onDismissDeleteConfirm = { ready { it.copy(showDeleteConfirm = false) } },
        onOpenOptions = { ready { it.copy(showOptions = true) } },
        onDismissOptions = { ready { it.copy(showOptions = false) } },
        onDestinationChange = { text -> ready { it.copy(options = it.options.copy(destination = text)) } },
        onDeleteAfterChange = { on -> ready { it.copy(options = it.options.copy(deleteAfterImport = on)) } },
        onRetry = { retryListing() },
        onBack = { backToSource() },
    )

    private fun requestImport() {
        val state = picker as? ImportPickerUiState.Ready ?: return
        when (importTapOutcome(state.selectedCount, state.options)) {
            ImportTapOutcome.Nothing -> Unit
            ImportTapOutcome.ConfirmDelete -> if (state.showDeleteConfirm) startImport(state) else ready { it.copy(showDeleteConfirm = true) }
            ImportTapOutcome.Start -> startImport(state)
        }
    }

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
        ready { it.copy(showDeleteConfirm = false) }
        GalleryImportWorker.enqueue(context, request)
        stage = ImportStage.Progress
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
