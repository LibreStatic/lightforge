package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.GeoEditBatch
import com.librestatic.lightforge.core.mediastore.GeoEditFailReason
import com.librestatic.lightforge.core.mediastore.GeoEditWriteResult
import com.librestatic.lightforge.core.mediastore.GpsSnapshot
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditMode
import com.librestatic.lightforge.core.model.GeoEditSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.places.LibraryPlace
import com.librestatic.lightforge.feature.places.RecentPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** Reads the facts about library rows and edits the library's location index. */
internal interface GeoEditStore {
    /** One source per key that has a library row; unknown keys are dropped. */
    suspend fun sources(keys: List<MediaKey>): List<GeoEditSource>

    /**
     * Makes the index show [coordinate] (null: no location) for the item. For a file that was just written
     * this re-reads the item first so the index follows the file's new generation.
     */
    suspend fun setLocation(key: MediaKey, kind: MediaKind, coordinate: GeoCoordinate?, fileWritten: Boolean)

    suspend fun libraryPlaces(): List<LibraryPlace>
    fun recents(): List<RecentPlace>
    suspend fun rememberRecent(coordinate: GeoCoordinate)
}

/** Writes and restores the EXIF location of a file the app has been granted write access to. */
internal interface GeoEditFiles {
    suspend fun apply(key: MediaKey, kind: MediaKind, coordinate: GeoCoordinate?): GeoEditWriteResult
    suspend fun restore(key: MediaKey, kind: MediaKind, snapshot: GpsSnapshot): GeoEditWriteResult
}

internal interface GeoEditJournalPort {
    fun write(batch: GeoEditBatch)
    fun read(id: String): GeoEditBatch?
    fun latest(): GeoEditBatch?
    fun delete(id: String)
}

/** The system write consent (MediaStore.createWriteRequest) machinery the controller borrows. */
internal interface GeoEditConsent {
    /** Starts a consent flow for [targets]; approved chunks arrive at [GeoEditController.onChunkApproved]. */
    fun requestWrite(targets: List<MediaActionTarget>)

    /** Drops the consent flow that is in progress. */
    fun abandon()
}

/** The picker is showing for [sources]; [initial] is where the map starts. */
internal data class GeoEditPickerState(
    val itemCount: Int,
    val canRemove: Boolean,
    val initial: GeoCoordinate?,
    val libraryPlaces: List<LibraryPlace>,
    val recents: List<RecentPlace>,
)

/** The privacy-aware summary shown after a location was picked (or removal chosen), before any file changes. */
internal data class GeoEditConfirmState(val mode: GeoEditMode, val summary: GeoEditSummary, val itemCount: Int)

internal data class GeoEditProgress(val done: Int, val total: Int, val undo: Boolean)

/**
 * Batch "Edit location" and its undo. Planning lives in [GeoEditBatchLogic]; this class sequences it: the
 * picker and confirmation, the journal written before any file is touched, the write consent (chunked by the
 * shared MediaStore action machinery), per-file writes with progress, and the summary.
 *
 * Only what reached disk is ever kept: a file that fails keeps its location everywhere, and cancelling (or
 * denying consent) leaves the files written so far in place, journaled, and undoable.
 */
internal class GeoEditController(
    private val scope: CoroutineScope,
    private val store: GeoEditStore,
    private val files: GeoEditFiles,
    private val journal: GeoEditJournalPort,
    private val consent: GeoEditConsent,
    private val clock: () -> Long,
    private val newId: () -> String,
    private val persist: (GeoEditPending?) -> Unit,
    restored: GeoEditPending?,
    private val onBatchStarted: () -> Unit = {},
) : WriteConsentOwner {
    private val mutablePicker = MutableStateFlow<GeoEditPickerState?>(null)
    val picker: StateFlow<GeoEditPickerState?> = mutablePicker

    private val mutableConfirm = MutableStateFlow<GeoEditConfirmState?>(null)
    val confirm: StateFlow<GeoEditConfirmState?> = mutableConfirm

    private val mutableProgress = MutableStateFlow<GeoEditProgress?>(null)
    val progress: StateFlow<GeoEditProgress?> = mutableProgress

    private val mutableOutcome = MutableStateFlow<GeoEditResult?>(null)
    val outcome: StateFlow<GeoEditResult?> = mutableOutcome

    private var sheetSources: List<GeoEditSource> = emptyList()
    private var pending: GeoEditPending? = restored
    private var activeBatch: GeoEditBatch? = null
    private val failures = HashMap<MediaKey, GeoEditFailReason>()
    private var restoredCount = 0
    private var done = 0
    private var cancelRequested = false
    private var writing = false
    private var outcomeCounter = 0L

    /** True while a batch owns the next approved write consent. */
    override val handlesWrite: Boolean get() = pending != null

    fun open(targets: List<MediaActionTarget>) {
        if (pending != null || targets.isEmpty()) return
        scope.launch {
            val sources = store.sources(targets.map { it.key }.distinct())
            if (sources.isEmpty()) return@launch
            sheetSources = sources
            val located = sources.mapNotNull { it.location }
            mutablePicker.value = GeoEditPickerState(
                itemCount = sources.size,
                canRemove = located.isNotEmpty(),
                initial = located.firstOrNull(),
                libraryPlaces = store.libraryPlaces(),
                recents = store.recents(),
            )
        }
    }

    /** Closes the picker and the confirmation without changing anything. */
    fun dismiss() {
        mutablePicker.value = null
        mutableConfirm.value = null
        sheetSources = emptyList()
    }

    /** The user picked a point or chose to remove the location: shows what that will do before anything changes. */
    fun choose(mode: GeoEditMode) {
        val sources = sheetSources
        if (sources.isEmpty() || pending != null) return
        mutablePicker.value = null
        mutableConfirm.value = GeoEditConfirmState(mode, GeoEditBatchLogic.summary(sources, mode), sources.size)
    }

    /** Back from the confirmation to the picker. */
    fun backToPicker() {
        if (sheetSources.isEmpty()) return
        mutableConfirm.value = null
        scope.launch {
            val located = sheetSources.mapNotNull { it.location }
            mutablePicker.value = GeoEditPickerState(
                itemCount = sheetSources.size,
                canRemove = located.isNotEmpty(),
                initial = located.firstOrNull(),
                libraryPlaces = store.libraryPlaces(),
                recents = store.recents(),
            )
        }
    }

    /** Applies the confirmed edit. */
    fun apply() {
        val mode = mutableConfirm.value?.mode ?: return
        val sources = sheetSources
        dismiss()
        if (sources.isEmpty() || pending != null) return
        val built = GeoEditBatchLogic.build(sources, mode)
        if (built.items.isEmpty()) {
            publish(GeoEditResult(nextOutcomeId(), GeoEditOutcomeKind.Applied, 0, 0, 0, built.unsupported, 0, 0, built.notChanged, null))
            return
        }
        scope.launch {
            val id = newId()
            try {
                // Only the latest batch stays undoable, so an older journal would restore over newer edits.
                journal.latest()?.let { journal.delete(it.id) }
                journal.write(GeoEditBatch(id, clock(), built.journalEntries))
            } catch (_: IOException) {
                return@launch
            }
            (mode as? GeoEditMode.Set)?.let { store.rememberRecent(it.coordinate) }
            begin(
                GeoEditPending(id, undo = false, items = ArrayList(built.items), unsupportedAtPlan = built.unsupported, notChangedAtPlan = built.notChanged),
                batch = null,
            )
        }
    }

    /** Restores the locations [batchId] changed, asking for write consent again for the files. */
    fun undo(batchId: String) {
        if (pending != null) return
        scope.launch {
            val batch = journal.read(batchId) ?: return@launch
            val plan = GeoEditBatchLogic.undoPlan(batch)
            val items = ArrayList<GeoEditPendingItem>()
            (plan.fileEntries.map { it to true } + plan.indexOnlyEntries.map { it to false }).mapTo(items) { (entry, writesFile) ->
                GeoEditPendingItem(entry.key, entry.kind, writesFile, entry.previousLocation?.latitude, entry.previousLocation?.longitude)
            }
            if (items.isEmpty()) {
                journal.delete(batchId)
                return@launch
            }
            begin(GeoEditPending(batchId, undo = true, items = items), batch)
        }
    }

    /** Stops between files. Files already written stay written. */
    fun cancel() {
        if (pending == null) return
        cancelRequested = true
        if (!writing) scope.launch {
            finish(cancelled = true)
            consent.abandon()
        }
    }

    fun consumeOutcome(id: Long) {
        if (mutableOutcome.value?.id == id) mutableOutcome.value = null
    }

    /**
     * A restored batch whose consent flow did not survive (the process died before it was staged) cannot
     * continue; it is closed so a later, unrelated write is not mistaken for it.
     */
    fun discardIfOrphaned(consentActive: Boolean) {
        if (pending != null && !consentActive) scope.launch { finish(cancelled = true) }
    }

    /**
     * Writes the locations of the approved [targets]. Returns false when the batch ended early (cancelled) and
     * the caller must drop the rest of the consent flow.
     */
    override suspend fun onChunkApproved(targets: List<MediaActionTarget>): Boolean {
        val current = pending ?: return true
        var batch: GeoEditBatch = loadBatch(current) ?: run {
            targets.forEach { failures[it.key] = GeoEditFailReason.IoError }
            return true
        }
        writing = true
        try {
            for (target in targets) {
                if (cancelRequested) break
                val item = current.items.firstOrNull { it.writesFile && it.key == target.key } ?: continue
                batch = if (current.undo) restoreOne(batch, item) else applyOne(batch, item)
                activeBatch = batch
                done++
                mutableProgress.value = GeoEditProgress(done, current.items.size, current.undo)
            }
        } finally {
            writing = false
        }
        if (cancelRequested) {
            finish(cancelled = true)
            return false
        }
        return true
    }

    /** Every consent chunk has been handled. */
    override suspend fun onActionComplete() {
        if (pending != null) finish(cancelled = false)
    }

    /** The user declined a consent request; what was already written stays. */
    override suspend fun onConsentDenied() {
        if (pending != null) finish(cancelled = true)
    }

    private suspend fun applyOne(batch: GeoEditBatch, item: GeoEditPendingItem): GeoEditBatch =
        when (val result = files.apply(item.key, item.kind, item.coordinate)) {
            is GeoEditWriteResult.Written -> {
                val updated = batch.copy(entries = batch.entries.map {
                    if (it.key == item.key) it.copy(snapshot = result.original) else it
                })
                // The journal learns the original before anything else follows, so a crash stays undoable.
                journal.write(updated)
                store.setLocation(item.key, item.kind, item.coordinate, fileWritten = true)
                updated
            }
            is GeoEditWriteResult.Failed -> {
                failures[item.key] = result.reason
                batch
            }
        }

    private suspend fun restoreOne(batch: GeoEditBatch, item: GeoEditPendingItem): GeoEditBatch {
        val entry = batch.entries.firstOrNull { it.key == item.key }
        val snapshot = entry?.snapshot ?: return batch
        return when (val result = files.restore(item.key, item.kind, snapshot)) {
            is GeoEditWriteResult.Written -> {
                // The file is the truth: what it held before is what the index shows again.
                store.setLocation(item.key, item.kind, snapshot.coordinate, fileWritten = true)
                restoredCount++
                batch.copy(entries = batch.entries - entry).also { journal.write(it) }
            }
            is GeoEditWriteResult.Failed -> {
                failures[item.key] = result.reason
                batch
            }
        }
    }

    private suspend fun finish(cancelled: Boolean) {
        val current = pending ?: return
        val batch = loadBatch(current) ?: GeoEditBatch(current.batchId, clock(), emptyList())
        val outcome = if (current.undo) finishUndo(current, batch, cancelled) else finishApply(current, batch, cancelled)
        pending = null
        persist(null)
        activeBatch = null
        failures.clear()
        restoredCount = 0
        done = 0
        cancelRequested = false
        mutableProgress.value = null
        outcome?.let(::publish)
    }

    private suspend fun finishApply(current: GeoEditPending, batch: GeoEditBatch, cancelled: Boolean): GeoEditResult? {
        val indexApplied = !cancelled
        if (indexApplied) {
            current.items.filter { !it.writesFile }.forEach { item ->
                store.setLocation(item.key, item.kind, item.coordinate, fileWritten = false)
            }
        }
        val kept = GeoEditBatchLogic.appliedEntries(batch, indexApplied)
        val undoId = if (kept.isEmpty()) {
            journal.delete(current.batchId)
            null
        } else {
            journal.write(batch.copy(entries = kept))
            current.batchId
        }
        val written = batch.entries.filter { it.snapshot != null }.mapTo(HashSet()) { it.key }
        val summary = GeoEditBatchLogic.summarizeApply(nextOutcomeId(), current, written, failures, indexApplied, cancelled, undoId)
        // Cancelling before anything changed leaves no trace worth reporting.
        return summary.takeUnless { cancelled && it.changed == 0 && it.removed == 0 && it.indexOnly == 0 }
    }

    private suspend fun finishUndo(current: GeoEditPending, batch: GeoEditBatch, cancelled: Boolean): GeoEditResult {
        var remaining = batch
        var restored = restoredCount
        if (!cancelled) {
            GeoEditBatchLogic.undoPlan(batch).indexOnlyEntries.forEach { entry ->
                store.setLocation(entry.key, entry.kind, entry.previousLocation, fileWritten = false)
                remaining = remaining.copy(entries = remaining.entries - entry)
                restored++
            }
        }
        val undoId = if (remaining.entries.isEmpty()) {
            journal.delete(current.batchId)
            null
        } else {
            journal.write(remaining)
            current.batchId
        }
        return GeoEditBatchLogic.summarizeUndo(
            nextOutcomeId(), restored, failures.values, if (cancelled) remaining.entries.size else 0, undoId,
        )
    }

    private fun begin(next: GeoEditPending, batch: GeoEditBatch?) {
        pending = next
        activeBatch = batch
        persist(next)
        failures.clear()
        restoredCount = 0
        done = 0
        cancelRequested = false
        mutableProgress.value = GeoEditProgress(0, next.items.size, next.undo)
        onBatchStarted()
        val targets = next.fileTargets.map { MediaActionTarget(it.key, it.kind) }
        if (targets.isEmpty()) scope.launch { finish(cancelled = false) } else consent.requestWrite(targets)
    }

    private fun loadBatch(current: GeoEditPending): GeoEditBatch? =
        activeBatch?.takeIf { it.id == current.batchId } ?: journal.read(current.batchId)?.also { activeBatch = it }

    private fun publish(outcome: GeoEditResult) {
        mutableOutcome.value = outcome
    }

    private fun nextOutcomeId(): Long = ++outcomeCounter
}
