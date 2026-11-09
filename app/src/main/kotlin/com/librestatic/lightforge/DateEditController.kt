package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.DateEditBatch
import com.librestatic.lightforge.core.mediastore.DateEditSkipReason
import com.librestatic.lightforge.core.mediastore.DateEditWriteResult
import com.librestatic.lightforge.core.mediastore.ExifDateSnapshot
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.DateEditMode
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.photos.DateEditSheetItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.ZoneId

/** Reads the facts about library rows and edits the library's capture-time overrides. */
internal interface DateEditStore {
    /** One source per key that has a library row; unknown keys are dropped. */
    suspend fun sources(keys: List<MediaKey>): List<DateEditSource>
    suspend fun putOverride(key: MediaKey, millis: Long)

    /** Puts [previous] back, or removes the override when there was none. */
    suspend fun restoreOverride(key: MediaKey, previous: DateEditOverride?)

    /** Re-reads the item so the timeline and details show the new date. */
    suspend fun refresh(key: MediaKey)
}

/** Writes and restores the EXIF date of a file the app has been granted write access to. */
internal interface DateEditFiles {
    suspend fun apply(key: MediaKey, kind: MediaKind, newMillis: Long): DateEditWriteResult
    suspend fun restore(key: MediaKey, kind: MediaKind, snapshot: ExifDateSnapshot): DateEditWriteResult
}

internal interface DateEditJournalPort {
    fun write(batch: DateEditBatch)
    fun read(id: String): DateEditBatch?
    fun latest(): DateEditBatch?
    fun delete(id: String)
}

/** The system write consent (MediaStore.createWriteRequest) machinery the controller borrows. */
internal interface DateEditConsent {
    /** Starts a consent flow for [targets]; approved chunks arrive at [DateEditController.onChunkApproved]. */
    fun requestWrite(targets: List<MediaActionTarget>)

    /** Drops the consent flow that is in progress. */
    fun abandon()
}

internal data class DateEditSheetState(val items: List<DateEditSheetItem>)

internal data class DateEditProgress(val done: Int, val total: Int, val undo: Boolean)

/**
 * Batch "Edit date and time" and its undo. Date math and grouping live in [DateEditBatchLogic]; this
 * class sequences them: the sheet, the journal written before any file is touched, the write consent
 * (chunked by the shared MediaStore action machinery), per-file writes with progress, and the summary.
 *
 * Only what reached disk is ever kept: a file that fails keeps its date everywhere, and cancelling (or
 * denying consent) leaves the files written so far in place, journaled, and undoable.
 */
internal class DateEditController(
    private val scope: CoroutineScope,
    private val store: DateEditStore,
    private val files: DateEditFiles,
    private val journal: DateEditJournalPort,
    private val consent: DateEditConsent,
    private val zone: () -> ZoneId,
    private val clock: () -> Long,
    private val newId: () -> String,
    private val persist: (DateEditPending?) -> Unit,
    restored: DateEditPending?,
    /** A file or index entry now carries [millis]; lets the open viewer show it before the sync does. */
    private val onApplied: (MediaKey, Long) -> Unit = { _, _ -> },
    private val onBatchStarted: () -> Unit = {},
) : WriteConsentOwner {
    private val mutableSheet = MutableStateFlow<DateEditSheetState?>(null)
    val sheet: StateFlow<DateEditSheetState?> = mutableSheet

    private val mutableProgress = MutableStateFlow<DateEditProgress?>(null)
    val progress: StateFlow<DateEditProgress?> = mutableProgress

    private val mutableOutcome = MutableStateFlow<DateEditOutcome?>(null)
    val outcome: StateFlow<DateEditOutcome?> = mutableOutcome

    private var sheetSources: List<DateEditSource> = emptyList()
    private var pending: DateEditPending? = restored
    private var activeBatch: DateEditBatch? = null
    private val failures = HashMap<MediaKey, DateEditSkipReason>()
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
            mutableSheet.value = DateEditSheetState(DateEditBatchLogic.sheetItems(sources))
        }
    }

    fun dismissSheet() {
        mutableSheet.value = null
        sheetSources = emptyList()
    }

    fun apply(mode: DateEditMode) {
        val sources = sheetSources
        dismissSheet()
        if (sources.isEmpty() || pending != null) return
        val built = try {
            DateEditBatchLogic.build(sources, mode, zone())
        } catch (_: IllegalArgumentException) {
            return
        } catch (_: ArithmeticException) {
            return
        }
        if (built.items.isEmpty()) {
            publish(DateEditOutcome(nextOutcomeId(), DateEditOutcomeKind.Applied, 0, 0, built.unsupported, 0, 0, 0, null))
            return
        }
        scope.launch {
            val id = newId()
            try {
                // Only the latest batch stays undoable, so an older journal would restore over newer edits.
                journal.latest()?.let { journal.delete(it.id) }
                journal.write(DateEditBatch(id, clock(), built.journalEntries))
            } catch (_: IOException) {
                return@launch
            }
            begin(DateEditPending(id, undo = false, items = ArrayList(built.items), unsupportedAtPlan = built.unsupported), batch = null)
        }
    }

    /** Restores the dates [batchId] changed, asking for write consent again for the files. */
    fun undo(batchId: String) {
        if (pending != null) return
        scope.launch {
            val batch = journal.read(batchId) ?: return@launch
            val plan = DateEditBatchLogic.undoPlan(batch)
            val items = ArrayList<DateEditPendingItem>()
            plan.fileEntries.mapTo(items) { DateEditPendingItem(it.key, it.kind, writesFile = true, newMillis = it.newMillis) }
            plan.indexOnlyEntries.mapTo(items) { DateEditPendingItem(it.key, it.kind, writesFile = false, newMillis = it.newMillis) }
            if (items.isEmpty()) {
                journal.delete(batchId)
                return@launch
            }
            begin(DateEditPending(batchId, undo = true, items = items), batch)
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
     * Writes the dates of the approved [targets]. Returns false when the batch ended early (cancelled) and
     * the caller must drop the rest of the consent flow.
     */
    override suspend fun onChunkApproved(targets: List<MediaActionTarget>): Boolean {
        val current = pending ?: return true
        var batch: DateEditBatch = loadBatch(current) ?: run {
            targets.forEach { failures[it.key] = DateEditSkipReason.IoError }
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
                mutableProgress.value = DateEditProgress(done, current.items.size, current.undo)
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

    private suspend fun applyOne(batch: DateEditBatch, item: DateEditPendingItem): DateEditBatch =
        when (val result = files.apply(item.key, item.kind, item.newMillis)) {
            is DateEditWriteResult.Written -> {
                val updated = batch.copy(entries = batch.entries.map {
                    if (it.key == item.key) it.copy(snapshot = result.original) else it
                })
                // The journal learns the original before anything else follows, so a crash stays undoable.
                journal.write(updated)
                store.putOverride(item.key, item.newMillis)
                store.refresh(item.key)
                onApplied(item.key, item.newMillis)
                updated
            }
            is DateEditWriteResult.Failed -> {
                failures[item.key] = result.reason
                batch
            }
        }

    private suspend fun restoreOne(batch: DateEditBatch, item: DateEditPendingItem): DateEditBatch {
        val entry = batch.entries.firstOrNull { it.key == item.key }
        val snapshot = entry?.snapshot ?: return batch
        return when (val result = files.restore(item.key, item.kind, snapshot)) {
            is DateEditWriteResult.Written -> {
                store.restoreOverride(item.key, previousOverrideOf(entry))
                store.refresh(item.key)
                restoredCount++
                batch.copy(entries = batch.entries - entry).also { journal.write(it) }
            }
            is DateEditWriteResult.Failed -> {
                failures[item.key] = result.reason
                batch
            }
        }
    }

    private suspend fun finish(cancelled: Boolean) {
        val current = pending ?: return
        val batch = loadBatch(current) ?: DateEditBatch(current.batchId, clock(), emptyList())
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

    private suspend fun finishApply(current: DateEditPending, batch: DateEditBatch, cancelled: Boolean): DateEditOutcome? {
        val indexApplied = !cancelled
        if (indexApplied) {
            current.items.filter { !it.writesFile }.forEach { item ->
                store.putOverride(item.key, item.newMillis)
                store.refresh(item.key)
                onApplied(item.key, item.newMillis)
            }
        }
        val kept = DateEditBatchLogic.appliedEntries(batch, indexApplied)
        val undoId = if (kept.isEmpty()) {
            journal.delete(current.batchId)
            null
        } else {
            journal.write(batch.copy(entries = kept))
            current.batchId
        }
        val written = batch.entries.filter { it.snapshot != null }.mapTo(HashSet()) { it.key }
        val summary = DateEditBatchLogic.summarizeApply(
            nextOutcomeId(), current, written, failures, indexApplied, cancelled, undoId,
        )
        // Cancelling before anything changed leaves no trace worth reporting.
        return summary.takeUnless { cancelled && it.changed == 0 && it.indexOnly == 0 }
    }

    private suspend fun finishUndo(current: DateEditPending, batch: DateEditBatch, cancelled: Boolean): DateEditOutcome {
        var remaining = batch
        var restored = restoredCount
        if (!cancelled) {
            DateEditBatchLogic.undoPlan(batch).indexOnlyEntries.forEach { entry ->
                store.restoreOverride(entry.key, previousOverrideOf(entry))
                store.refresh(entry.key)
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
        return DateEditBatchLogic.summarizeUndo(
            nextOutcomeId(), restored, failures.values, if (cancelled) remaining.entries.size else 0, undoId,
        )
    }

    private fun begin(next: DateEditPending, batch: DateEditBatch?) {
        pending = next
        activeBatch = batch
        persist(next)
        failures.clear()
        restoredCount = 0
        done = 0
        cancelRequested = false
        mutableProgress.value = DateEditProgress(0, next.items.size, next.undo)
        onBatchStarted()
        val targets = next.fileTargets.map { MediaActionTarget(it.key, it.kind) }
        if (targets.isEmpty()) scope.launch { finish(cancelled = false) } else consent.requestWrite(targets)
    }

    private fun loadBatch(current: DateEditPending): DateEditBatch? =
        activeBatch?.takeIf { it.id == current.batchId } ?: journal.read(current.batchId)?.also { activeBatch = it }

    private fun previousOverrideOf(entry: com.librestatic.lightforge.core.mediastore.DateEditJournalEntry): DateEditOverride? =
        entry.previousTimelineSortMillis?.let { DateEditOverride(it, entry.previousDateTakenMillis) }

    private fun publish(outcome: DateEditOutcome) {
        mutableOutcome.value = outcome
    }

    private fun nextOutcomeId(): Long = ++outcomeCounter
}
