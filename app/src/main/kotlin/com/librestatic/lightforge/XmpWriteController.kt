package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.mediastore.XmpAnnotations
import com.librestatic.lightforge.core.mediastore.XmpEditBatch
import com.librestatic.lightforge.core.mediastore.XmpEditJournalEntry
import com.librestatic.lightforge.core.mediastore.XmpSkipReason
import com.librestatic.lightforge.core.mediastore.XmpWriteResult
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** Who answers the system write consent of the shared MediaStore action machinery. */
internal interface WriteConsentOwner {
    /** True while a batch owns the next approved write consent. */
    val handlesWrite: Boolean

    /** Writes the approved [targets]; false when the batch ended early and the consent flow must be dropped. */
    suspend fun onChunkApproved(targets: List<MediaActionTarget>): Boolean
    suspend fun onActionComplete()
    suspend fun onConsentDenied()
}

internal data class XmpTarget(val key: MediaKey, val mimeType: String)

internal interface XmpWriteStore {
    /** One target per key that has a library row. */
    suspend fun targets(keys: List<MediaKey>): List<XmpTarget>

    /** What the library stores for [key]: the values to embed. */
    suspend fun annotationsOf(key: MediaKey): XmpAnnotations
    suspend fun refresh(key: MediaKey)
}

internal interface XmpWriteFiles {
    suspend fun write(key: MediaKey, annotations: XmpAnnotations): XmpWriteResult
    suspend fun restore(key: MediaKey, previousPacket: ByteArray?): XmpWriteResult
}

internal interface XmpJournalPort {
    fun write(batch: XmpEditBatch)
    fun read(id: String): XmpEditBatch?
    fun delete(id: String)
}

/** Asked before any file is touched: [eligible] JPEG files will be rewritten, [skipped] cannot carry XMP. */
internal data class XmpConfirmState(val eligible: List<MediaKey>, val skipped: Int)

internal data class XmpProgress(val done: Int, val total: Int, val undo: Boolean)

internal enum class XmpOutcomeKind { Written, Undone }

/** [skippedFormat] counts non-JPEG files and JPEGs with an XMP this editor refuses (extended, oversized). */
internal data class XmpOutcome(
    val id: Long,
    val kind: XmpOutcomeKind,
    val changed: Int,
    val skippedFormat: Int,
    val failed: Int,
    val undoBatchId: String?,
)

/**
 * "Write tags and rating to the file (XMP)" and its undo, for JPEG files. The user confirms first (the
 * system write consent follows); each file is rewritten after its previous XMP packet reached the journal,
 * so what was written is always undoable. Only the latest batch stays undoable. Like the date edit, files
 * written before a cancel or a denied consent stay written.
 */
internal class XmpWriteController(
    private val scope: CoroutineScope,
    private val store: XmpWriteStore,
    private val files: XmpWriteFiles,
    private val journal: XmpJournalPort,
    private val consent: DateEditConsent,
    private val clock: () -> Long,
    private val newId: () -> String,
    /** True while another batch (date edit) owns the write consent. */
    private val busy: () -> Boolean = { false },
) : WriteConsentOwner {
    private val mutableConfirm = MutableStateFlow<XmpConfirmState?>(null)
    val confirm: StateFlow<XmpConfirmState?> = mutableConfirm

    private val mutableProgress = MutableStateFlow<XmpProgress?>(null)
    val progress: StateFlow<XmpProgress?> = mutableProgress

    private val mutableOutcome = MutableStateFlow<XmpOutcome?>(null)
    val outcome: StateFlow<XmpOutcome?> = mutableOutcome

    private var running: Run? = null
    private var latestBatchId: String? = null
    private var outcomeCounter = 0L

    private class Run(
        val batchId: String,
        val undo: Boolean,
        val keys: List<MediaKey>,
        val skippedFormat: Int,
        var entries: List<XmpEditJournalEntry>,
    ) {
        var changed = 0
        var failed = 0
        var skipped = skippedFormat
        var done = 0
        var cancelRequested = false
        var writing = false
    }

    override val handlesWrite: Boolean get() = running != null

    /** Asks for confirmation to write the stored tags, rating and description of [keys] into their JPEG files. */
    fun request(keys: List<MediaKey>) {
        if (running != null || busy() || keys.isEmpty()) return
        scope.launch {
            val targets = store.targets(keys.distinct())
            if (targets.isEmpty()) return@launch
            val eligible = targets.filter { XmpEligibility.isJpeg(it.mimeType) }.map { it.key }
            if (eligible.isEmpty()) {
                publish(XmpOutcome(nextId(), XmpOutcomeKind.Written, 0, targets.size, 0, null))
                return@launch
            }
            mutableConfirm.value = XmpConfirmState(eligible, targets.size - eligible.size)
        }
    }

    fun dismissConfirm() {
        mutableConfirm.value = null
    }

    /** The user agreed: the system write consent comes next. */
    fun confirmWrite() {
        val state = mutableConfirm.value ?: return
        mutableConfirm.value = null
        if (running != null || busy()) return
        val batchId = newId()
        begin(Run(batchId, undo = false, state.eligible, state.skipped, emptyList()))
    }

    /** Restores the XMP that batch [batchId] replaced, asking for write consent again. */
    fun undo(batchId: String) {
        if (running != null || busy()) return
        scope.launch {
            val batch = journal.read(batchId) ?: return@launch
            if (batch.entries.isEmpty()) {
                journal.delete(batchId)
                return@launch
            }
            begin(Run(batchId, undo = true, batch.entries.map { it.key }, 0, batch.entries))
        }
    }

    /** Stops between files. Files already written stay written. */
    fun cancel() {
        val run = running ?: return
        run.cancelRequested = true
        if (!run.writing) scope.launch {
            finish(cancelled = true)
            consent.abandon()
        }
    }

    fun consumeOutcome(id: Long) {
        if (mutableOutcome.value?.id == id) mutableOutcome.value = null
    }

    override suspend fun onChunkApproved(targets: List<MediaActionTarget>): Boolean {
        val run = running ?: return true
        run.writing = true
        try {
            for (target in targets) {
                if (run.cancelRequested) break
                if (target.key !in run.keys) continue
                if (run.undo) restoreOne(run, target.key) else writeOne(run, target.key)
                run.done++
                mutableProgress.value = XmpProgress(run.done, run.keys.size, run.undo)
            }
        } finally {
            run.writing = false
        }
        if (run.cancelRequested) {
            finish(cancelled = true)
            return false
        }
        return true
    }

    override suspend fun onActionComplete() {
        if (running != null) finish(cancelled = false)
    }

    override suspend fun onConsentDenied() {
        if (running != null) finish(cancelled = true)
    }

    private suspend fun writeOne(run: Run, key: MediaKey) {
        when (val result = files.write(key, store.annotationsOf(key))) {
            is XmpWriteResult.Written -> {
                // The journal learns the previous packet before anything else follows, so a crash stays undoable.
                val entries = run.entries + XmpEditJournalEntry(key, result.previousPacket)
                try {
                    journal.write(XmpEditBatch(run.batchId, clock(), entries))
                } catch (_: IOException) {
                    // The file is written; only its undo is lost.
                }
                run.entries = entries
                run.changed++
                store.refresh(key)
            }
            is XmpWriteResult.Skipped -> when (result.reason) {
                XmpSkipReason.NotJpeg, XmpSkipReason.ExtendedXmp, XmpSkipReason.PacketTooLarge,
                XmpSkipReason.Malformed, XmpSkipReason.FileTooLarge -> run.skipped++
                XmpSkipReason.ReadOnly, XmpSkipReason.IoError -> run.failed++
            }
        }
    }

    private suspend fun restoreOne(run: Run, key: MediaKey) {
        val entry = run.entries.firstOrNull { it.key == key } ?: return
        when (files.restore(key, entry.previousPacket)) {
            is XmpWriteResult.Written -> {
                run.entries = run.entries - entry
                run.changed++
                runCatching { journal.write(XmpEditBatch(run.batchId, clock(), run.entries)) }
                store.refresh(key)
            }
            is XmpWriteResult.Skipped -> run.failed++
        }
    }

    private fun finish(cancelled: Boolean) {
        val run = running ?: return
        val undoId = if (run.undo) {
            if (run.entries.isEmpty()) { journal.delete(run.batchId); null } else run.batchId
        } else {
            if (run.entries.isEmpty()) {
                journal.delete(run.batchId)
                null
            } else {
                // Only the latest batch stays undoable: an older journal would restore over newer writes.
                latestBatchId?.takeIf { it != run.batchId }?.let(journal::delete)
                latestBatchId = run.batchId
                run.batchId
            }
        }
        running = null
        mutableProgress.value = null
        val untouched = run.keys.size - run.done
        val outcome = XmpOutcome(
            nextId(),
            if (run.undo) XmpOutcomeKind.Undone else XmpOutcomeKind.Written,
            run.changed,
            run.skipped,
            run.failed + if (cancelled) untouched.coerceAtLeast(0) else 0,
            undoId,
        )
        // Cancelling before any file was touched leaves nothing worth reporting.
        if (!(cancelled && run.done == 0)) publish(outcome)
    }

    private fun begin(run: Run) {
        running = run
        mutableProgress.value = XmpProgress(0, run.keys.size, run.undo)
        if (run.undo) latestBatchId = run.batchId
        consent.requestWrite(run.keys.map { MediaActionTarget(it, MediaKind.Image) })
    }

    private fun publish(outcome: XmpOutcome) {
        mutableOutcome.value = outcome
    }

    private fun nextId(): Long = ++outcomeCounter
}

internal object XmpEligibility {
    fun isJpeg(mimeType: String): Boolean = mimeType.trim().equals("image/jpeg", ignoreCase = true)
}

/**
 * Picks the one owner of the next approved write consent: none while a single-item mutation or path move is pending,
 * and none when zero or several owners claim it (an ambiguous grant is never routed).
 */
internal fun <T> pickWriteConsentOwner(blocked: Boolean, owners: List<T>, handlesWrite: (T) -> Boolean): T? =
    if (blocked) null else owners.filter(handlesWrite).singleOrNull()
