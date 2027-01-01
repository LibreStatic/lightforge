package com.librestatic.lightforge

import android.content.ContentResolver
import com.librestatic.lightforge.core.mediastore.AdvancedResult
import com.librestatic.lightforge.core.mediastore.AdvancedStorage
import com.librestatic.lightforge.core.mediastore.BatchRenameItem
import com.librestatic.lightforge.core.mediastore.BatchRenameOrdering
import com.librestatic.lightforge.core.mediastore.BatchRenamePlanner
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.mediastore.PlannedRename
import com.librestatic.lightforge.core.mediastore.RenameOrderEntry
import com.librestatic.lightforge.core.mediastore.RenamePattern
import com.librestatic.lightforge.core.mediastore.RenamePatternError
import com.librestatic.lightforge.core.mediastore.RenamePatternResult
import com.librestatic.lightforge.core.mediastore.RenameStatus
import com.librestatic.lightforge.core.mediastore.ScopedMediaOperations
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the batch rename needs to know about one selected library item. */
internal data class BatchRenameSource(
    val key: MediaKey,
    val kind: MediaKind,
    val volumeName: String,
    val relativePath: String,
    val displayName: String,
    val dateMillis: Long,
    val albumName: String?,
)

internal enum class BatchEntryState { Pending, Done, Failed }

/** One line of the batch journal: the file, the name it had and the name it is getting. */
internal data class BatchRenameEntry(
    val key: MediaKey,
    val kind: MediaKind,
    val relativePath: String,
    val oldName: String,
    val newName: String,
    val state: BatchEntryState = BatchEntryState.Pending,
) {
    val folderKey: String get() = "${key.volumeName}:$relativePath"
}

/**
 * The record of the latest batch, rewritten atomically after every change. It is what Undo reads, and
 * what shows an interrupted batch (entries still [BatchEntryState.Pending]) instead of losing it.
 */
internal class BatchRenameJournal(private val file: File) {
    @Synchronized fun read(): Pair<Long, List<BatchRenameEntry>> = runCatching {
        if (!file.exists()) return 0L to emptyList()
        var id = 0L
        val entries = file.readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 8) return@mapNotNull null
            id = p[0].toLongOrNull() ?: return@mapNotNull null
            BatchRenameEntry(
                key = MediaKey(p[1], p[2].toLongOrNull() ?: return@mapNotNull null),
                kind = if (p[3] == "V") MediaKind.Video else MediaKind.Image,
                relativePath = decode(p[4]),
                oldName = decode(p[5]),
                newName = decode(p[6]),
                state = BatchEntryState.entries.firstOrNull { it.name == p[7] } ?: BatchEntryState.Failed,
            )
        }
        id to entries
    }.getOrDefault(0L to emptyList())

    @Synchronized fun write(id: Long, entries: List<BatchRenameEntry>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(entries.joinToString("\n") { e ->
            listOf(
                id, e.key.volumeName, e.key.mediaStoreId, if (e.kind == MediaKind.Video) "V" else "I",
                encode(e.relativePath), encode(e.oldName), encode(e.newName), e.state.name,
            ).joinToString("\t")
        })
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    private fun decode(value: String) = URLDecoder.decode(value, "UTF-8")
}

/** The rename the open sheet would do, recomputed whenever the pattern changes. */
internal data class BatchRenameDraft(
    val sources: List<BatchRenameSource>,
    val pattern: String = DefaultPattern,
    val patternError: RenamePatternError? = null,
    val plan: List<PlannedRename<MediaKey>> = emptyList(),
) {
    val changing: Int get() = plan.count { it.status == RenameStatus.Renamed || it.status == RenameStatus.RenamedWithSuffix }

    companion object { const val DefaultPattern = "{date}_{n:3}" }
}

internal data class BatchRenameSummary(
    val batchId: Long,
    val renamed: Int,
    val failed: Int,
    val cancelled: Boolean,
    val isUndo: Boolean,
)

internal sealed interface BatchRenameProgress {
    data object Idle : BatchRenameProgress
    data class Working(val done: Int, val total: Int) : BatchRenameProgress
    data class Finished(val summary: BatchRenameSummary) : BatchRenameProgress
}

/**
 * Plans and applies a pattern rename of many library items. [advanced] is non-null while All files
 * access is on: files are then renamed by path (their sidecars with them) with no confirmation.
 * Otherwise the caller asks the system for write consent over [beginScopedConsent]'s targets and hands
 * each approved chunk to [onChunkApproved]. Every change goes through the journal first, so Undo restores the old names.
 */
internal class BatchRenameController(
    private val journal: BatchRenameJournal,
    private val scope: CoroutineScope,
    private val resolver: () -> ContentResolver,
    private val advanced: () -> AdvancedStorage?,
    /** The names taken in a folder on the device right now, see [FolderNameReader]. */
    private val existingNames: suspend (volumeName: String, relativePath: String) -> Set<String>,
    private val loadSources: suspend (List<MediaKey>) -> List<BatchRenameSource>,
    private val applyHint: suspend (MediaKey) -> Unit,
    /** The name the file has on the device right now, or null when it is gone. */
    private val currentName: suspend (MediaActionTarget) -> String?,
) : WriteConsentOwner {
    private val mutableDraft = MutableStateFlow<BatchRenameDraft?>(null)
    val draft: StateFlow<BatchRenameDraft?> = mutableDraft.asStateFlow()
    private val mutableProgress = MutableStateFlow<BatchRenameProgress>(BatchRenameProgress.Idle)
    val progress: StateFlow<BatchRenameProgress> = mutableProgress.asStateFlow()

    private val mutableRecovery = MutableStateFlow<BatchRenameRecoveryPlan?>(null)
    val recovery: StateFlow<BatchRenameRecoveryPlan?> = mutableRecovery.asStateFlow()

    private val runLock = Mutex()
    @Volatile private var cancelRequested = false
    private var existing: Map<String, Set<String>> = emptyMap()
    private var planJob: Job? = null
    private var batchId = 0L
    private var undoable = false

    val advancedActive: Boolean get() = advanced() != null

    /** True while a scoped batch owns the next approved write consent. */
    @Volatile override var handlesWrite = false
        private set

    fun open(keys: List<MediaKey>) {
        if (mutableProgress.value is BatchRenameProgress.Working) return
        scope.launch(Dispatchers.IO) {
            // The library can lag behind a rename or an undo that just ran; the device knows the real name.
            val sources = loadSources(keys).map { source ->
                val name = currentName(MediaActionTarget(source.key, source.kind))
                if (name.isNullOrBlank() || name == source.displayName) source else source.copy(displayName = name)
            }
            if (sources.isEmpty()) return@launch
            existing = sources.map { it.volumeName to it.relativePath }.distinct()
                .associate { (volume, path) -> "$volume:$path" to existingNames(volume, path) }
            mutableDraft.value = BatchRenameDraft(sources)
            replan(BatchRenameDraft.DefaultPattern)
        }
    }

    fun updatePattern(pattern: String) {
        if (mutableDraft.value?.sources == null) return
        replan(pattern)
    }

    fun dismiss() {
        if (mutableProgress.value is BatchRenameProgress.Working) return
        planJob?.cancel()
        mutableDraft.value = null
    }

    fun consumeFinished() {
        if (mutableProgress.value is BatchRenameProgress.Finished) mutableProgress.value = BatchRenameProgress.Idle
    }

    fun cancel() { cancelRequested = true }

    private fun replan(pattern: String) {
        val base = mutableDraft.value ?: return
        planJob?.cancel()
        planJob = scope.launch(Dispatchers.Default) {
            val parsed = RenamePattern.parse(pattern)
            val next = when (parsed) {
                is RenamePatternResult.Invalid -> base.copy(pattern = pattern, patternError = parsed.reason, plan = emptyList())
                is RenamePatternResult.Valid -> base.copy(
                    pattern = pattern,
                    patternError = null,
                    plan = BatchRenamePlanner.plan(
                        items = base.sources.map {
                            BatchRenameItem(it.key, it.displayName, it.dateMillis, it.albumName, "${it.volumeName}:${it.relativePath}")
                        },
                        pattern = parsed.pattern,
                        existingNamesByFolder = existing,
                        locale = Locale.getDefault(),
                        zone = ZoneId.systemDefault(),
                    ),
                )
            }
            mutableDraft.value = next.takeIf { mutableDraft.value != null }
        }
    }

    /**
     * Writes the journal for the open draft and returns the batch id plus the targets to ask the
     * system about in the first chunk (empty while the advanced mode renames by path).
     */
    suspend fun begin(): Long? {
        val draft = mutableDraft.value ?: return null
        val byKey = draft.sources.associateBy { it.key }
        val entries = draft.plan.filter { it.status == RenameStatus.Renamed || it.status == RenameStatus.RenamedWithSuffix }
            .mapNotNull { p -> byKey[p.key]?.let { BatchRenameEntry(it.key, it.kind, it.relativePath, p.oldName, p.newName) } }
        if (entries.isEmpty()) return null
        return start(entries, isUndo = false)
    }

    /** Starts the reverse of the last finished batch; null when there is nothing to restore. */
    suspend fun beginUndo(): Long? {
        val (_, entries) = withContext(Dispatchers.IO) { journal.read() }
        val back = entries.filter { it.state == BatchEntryState.Done }
            .map { it.copy(oldName = it.newName, newName = it.oldName, state = BatchEntryState.Pending) }
        if (back.isEmpty()) return null
        return start(back, isUndo = true)
    }

    private suspend fun start(entries: List<BatchRenameEntry>, isUndo: Boolean): Long = withContext(Dispatchers.IO) {
        cancelRequested = false
        undoable = isUndo
        batchId = System.currentTimeMillis()
        journal.write(batchId, entries)
        mutableProgress.value = BatchRenameProgress.Working(0, entries.size)
        batchId
    }

    /**
     * Scoped storage: the targets to put in the system write request, in an order that lets a chunk
     * rename without meeting a name another chunk still holds. From here on the controller [handlesWrite]
     * until [onActionComplete], [onConsentDenied] or a cancel ends the batch.
     */
    suspend fun beginScopedConsent(): List<MediaActionTarget> = withContext(Dispatchers.IO) {
        val pending = journal.read().second.filter { it.state == BatchEntryState.Pending }
        val steps = BatchRenameOrdering.order(pending.map { RenameOrderEntry(it.folderKey, it.oldName, it.newName) })
        handlesWrite = true
        steps.map { it.index }.distinct().map { MediaActionTarget(pending[it].key, pending[it].kind) }
    }

    /**
     * Renames only the entries the system approved. Returns false once the batch is over early (the
     * user cancelled), so the caller drops the rest of the consent flow.
     */
    override suspend fun onChunkApproved(approved: List<MediaActionTarget>): Boolean = runLock.withLock {
        withContext(Dispatchers.IO) {
            if (!handlesWrite) return@withContext true
            val approvedKeys = approved.mapTo(HashSet()) { it.key }
            runEntries({ it.key in approvedKeys }) { entry, name ->
                val target = MediaActionTarget(entry.key, entry.kind)
                runCatching { ScopedMediaOperations.rename(resolver(), target, name) }.isSuccess
            }
            if (cancelRequested) { finish(); false } else true
        }
    }

    /** Every consent chunk has been handled; what the system did not approve stays as it was. */
    override suspend fun onActionComplete(): Unit = runLock.withLock {
        if (handlesWrite) withContext(Dispatchers.IO) { finish() }
    }

    /** The user declined a consent request; what was already renamed stays. */
    override suspend fun onConsentDenied(): Unit = onActionComplete()

    /** True when the journal still holds entries nobody has settled (the app stopped mid-batch). */
    suspend fun hasPending(): Boolean = withContext(Dispatchers.IO) {
        journal.read().second.any { it.state == BatchEntryState.Pending }
    }

    /** All files access: renames every pending entry by path, with sidecars, and finishes. */
    suspend fun applyAdvanced() = runLock.withLock {
        withContext(Dispatchers.IO) {
            val storage = advanced()
            runEntries({ true }) { entry, name ->
                storage != null && renameByPath(storage, entry, name)
            }
            finish()
        }
    }

    private suspend fun renameByPath(storage: AdvancedStorage, entry: BatchRenameEntry, name: String): Boolean {
        val volume = entry.key.volumeName
        val from = storage.absolutePathOf(volume, entry.relativePath, currentName(entry)) ?: return false
        val to = storage.absolutePathOf(volume, entry.relativePath, name) ?: return false
        if (storage.renameInPlace(from, to) != AdvancedResult.Done) return false
        // Companions follow the final name only; a temporary parking name would leave them behind.
        if (name == entry.newName) renameSidecars(storage, entry)
        return true
    }

    private fun renameSidecars(storage: AdvancedStorage, entry: BatchRenameEntry) {
        val volume = entry.key.volumeName
        fun stem(name: String) = name.substringBeforeLast('.', name)
        SidecarExtensions.forEach { extension ->
            listOf(
                "${stem(entry.oldName)}.$extension" to "${stem(entry.newName)}.$extension",
                "${entry.oldName}.$extension" to "${entry.newName}.$extension",
            ).forEach { (old, new) ->
                val oldPath = storage.absolutePathOf(volume, entry.relativePath, old) ?: return@forEach
                val newPath = storage.absolutePathOf(volume, entry.relativePath, new) ?: return@forEach
                val oldFile = File(oldPath)
                val newFile = File(newPath)
                if (oldFile.isFile && !newFile.exists()) runCatching { oldFile.renameTo(newFile) }
            }
        }
    }

    // The name a file has right now: a parked entry is renamed from its temporary name.
    private val parkedNames = HashMap<MediaKey, String>()
    private fun currentName(entry: BatchRenameEntry) = parkedNames[entry.key] ?: entry.oldName

    /**
     * Runs the pending entries accepted by [include] in an order that never meets a taken name (a
     * swap parks one file under a temporary name). A cancel waits until nothing is parked.
     */
    private suspend fun runEntries(include: (BatchRenameEntry) -> Boolean, rename: suspend (BatchRenameEntry, String) -> Boolean) {
        val (id, all) = journal.read()
        val entries = all.toMutableList()
        val todo = entries.indices.filter { entries[it].state == BatchEntryState.Pending && include(entries[it]) }
        val steps = BatchRenameOrdering.order(todo.map { RenameOrderEntry(entries[it].folderKey, entries[it].oldName, entries[it].newName) })
        val failed = HashSet<Int>()
        val parked = HashSet<Int>()
        var done = entries.count { it.state != BatchEntryState.Pending }
        parkedNames.clear()
        for (step in steps) {
            if (cancelRequested && parked.isEmpty()) break
            val index = todo[step.index]
            if (step.index in failed) continue
            val entry = entries[index]
            val ok = rename(entry, step.toName)
            if (step.temporary) {
                if (ok) { parked += step.index; parkedNames[entry.key] = step.toName } else failed += step.index
                continue
            }
            parked -= step.index
            parkedNames.remove(entry.key)
            entries[index] = entry.copy(state = if (ok) BatchEntryState.Done else BatchEntryState.Failed)
            if (ok) applyHint(entry.key)
            done++
            journal.write(id, entries)
            mutableProgress.value = BatchRenameProgress.Working(done, entries.size)
        }
        // A failed parking leaves its entry pending; it counts as failed rather than being retried forever.
        failed.forEach { entries[todo[it]] = entries[todo[it]].copy(state = BatchEntryState.Failed) }
        journal.write(id, entries)
    }

    private fun finish() {
        val (id, entries) = journal.read()
        val summary = BatchRenameSummary(
            batchId = id,
            renamed = entries.count { it.state == BatchEntryState.Done },
            failed = entries.count { it.state == BatchEntryState.Failed },
            cancelled = entries.any { it.state == BatchEntryState.Pending },
            isUndo = undoable,
        )
        // Nothing stays pending once a batch is over, or the next start would take it for an interrupted one.
        journal.write(id, entries.map { if (it.state == BatchEntryState.Pending) it.copy(state = BatchEntryState.Failed) else it })
        cancelRequested = false
        handlesWrite = false
        mutableDraft.value = null
        mutableProgress.value = BatchRenameProgress.Finished(summary)
    }

    /**
     * A batch the app stopped in the middle of: files parked under a temporary name are found, and the
     * user chooses between restoring them, undoing the whole batch or keeping what was renamed.
     */
    suspend fun checkInterrupted() = runLock.withLock {
        withContext(Dispatchers.IO) {
            if (mutableProgress.value is BatchRenameProgress.Working) return@withContext
            val (id, entries) = journal.read()
            if (entries.none { it.state == BatchEntryState.Pending }) return@withContext
            val current = entries.filter { it.state == BatchEntryState.Pending }
                .associate { it.key to currentName(MediaActionTarget(it.key, it.kind)) }
            val plan = BatchRenameRecovery.plan(entries, current)
            journal.write(id, plan.resolved)
            if (plan.needsDecision) mutableRecovery.value = plan else settleInterrupted()
        }
    }

    /** Closes the interrupted batch: whatever is still pending is now treated as not renamed. */
    fun keepInterrupted() {
        mutableRecovery.value = null
        settleInterrupted()
    }

    private fun settleInterrupted() {
        val (id, entries) = journal.read()
        journal.write(id, entries.map { if (it.state == BatchEntryState.Pending) it.copy(state = BatchEntryState.Failed) else it })
    }

    fun postponeRecovery() { mutableRecovery.value = null }

    /** Starts the restore, and with [undoRenamed] also the undo, of the interrupted batch. */
    suspend fun beginRecovery(undoRenamed: Boolean): Long? {
        val plan = mutableRecovery.value ?: return null
        val entries = BatchRenameRecovery.restoreEntries(plan, undoRenamed)
        mutableRecovery.value = null
        if (entries.isEmpty()) return null
        return start(entries, isUndo = true)
    }

    companion object {
        private val SidecarExtensions = listOf("xmp", "srt", "vtt")
    }
}
