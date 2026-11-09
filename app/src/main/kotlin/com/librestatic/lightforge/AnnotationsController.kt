package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.photos.TagsRatingRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the library stores about one item. */
internal data class ItemAnnotationDetail(val tags: List<String>, val rating: Int, val description: String)

/** Reads and writes tags, ratings and descriptions. Writes apply to every key given; unknown keys are ignored. */
internal interface AnnotationsStore {
    suspend fun snapshot(keys: Collection<MediaKey>): Map<MediaKey, ItemAnnotationState>
    suspend fun addTags(keys: Collection<MediaKey>, tags: Collection<String>)
    suspend fun removeTags(keys: Collection<MediaKey>, tags: Collection<String>)
    suspend fun setRating(keys: Collection<MediaKey>, rating: Int)
    suspend fun setDescription(key: MediaKey, description: String)
    fun observeItem(key: MediaKey): Flow<ItemAnnotationDetail>

    /** Tags in use in the library, most used first. */
    fun observeTagSuggestions(): Flow<List<String>>
}

internal data class AnnotationsSheetState(val keys: List<MediaKey>, val existingTags: List<String>)

internal enum class AnnotationsOutcomeKind { Applied, Undone }

/** The result of a batch, shown as a snackbar; [id] distinguishes outcomes so each is shown once. */
internal data class AnnotationsOutcome(val id: Long, val kind: AnnotationsOutcomeKind, val changed: Int, val canUndo: Boolean)

/**
 * Tags, rating and description editing. Single-item edits (the viewer's Details panel) write straight through; the batch
 * "Tags and rating" sheet snapshots the affected items before writing, so [undo] can restore exactly what was there. The
 * undo is kept in memory for the latest batch only.
 */
internal class AnnotationsController(
    private val scope: CoroutineScope,
    private val store: AnnotationsStore,
    private val selectionKeys: suspend () -> List<MediaKey>,
    private val onBatchApplied: () -> Unit = {},
    /** Starts "write the stored values to the JPEG files (XMP)" for [keys]. */
    private val onWriteToFiles: (List<MediaKey>) -> Unit = {},
) {
    private val mutableSheet = MutableStateFlow<AnnotationsSheetState?>(null)
    val sheet: StateFlow<AnnotationsSheetState?> = mutableSheet

    private val mutableOutcome = MutableStateFlow<AnnotationsOutcome?>(null)
    val outcome: StateFlow<AnnotationsOutcome?> = mutableOutcome

    val tagSuggestions: StateFlow<List<String>> =
        store.observeTagSuggestions().stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var nextId = 0L
    private var undoSteps: List<AnnotationUndoStep> = emptyList()
    private var undoOutcomeId = -1L

    /** Opens the batch sheet for the current selection. */
    fun openForSelection() {
        scope.launch { open(selectionKeys()) }
    }

    /** Opens the batch sheet for [keys]. */
    suspend fun open(keys: List<MediaKey>) {
        if (keys.isEmpty()) return
        val states = store.snapshot(keys)
        mutableSheet.value = AnnotationsSheetState(keys, unionOfTags(states.values))
    }

    fun dismissSheet() {
        mutableSheet.value = null
    }

    /** From the batch sheet: writes the stored values of the sheet's items to their files; the sheet closes. */
    fun writeSheetToFiles() {
        val keys = mutableSheet.value?.keys ?: return
        mutableSheet.value = null
        onWriteToFiles(keys)
    }

    fun writeToFile(key: MediaKey) = onWriteToFiles(listOf(key))

    /** Writes [request] to the items the sheet was opened for and offers an undo for what changed. */
    fun apply(request: TagsRatingRequest) {
        val keys = mutableSheet.value?.keys ?: return
        mutableSheet.value = null
        if (request.isEmpty) return
        scope.launch {
            val plan = planAnnotationBatch(request, keys, store.snapshot(keys))
            if (request.removeTags.isNotEmpty()) store.removeTags(keys, request.removeTags)
            if (request.addTags.isNotEmpty()) store.addTags(keys, request.addTags)
            request.rating?.let { store.setRating(keys, it) }
            undoSteps = plan.steps
            val id = nextId++
            undoOutcomeId = id
            onBatchApplied()
            mutableOutcome.value = AnnotationsOutcome(id, AnnotationsOutcomeKind.Applied, plan.changedItems, canUndo = plan.steps.isNotEmpty())
        }
    }

    /** Restores the items of the batch that outcome [id] reported, unless a later batch replaced it. */
    fun undo(id: Long) {
        if (id != undoOutcomeId) return
        val steps = undoSteps
        undoSteps = emptyList()
        scope.launch {
            steps.forEach { step ->
                if (step.addedTags.isNotEmpty()) store.removeTags(step.keys, step.addedTags)
                if (step.removedTags.isNotEmpty()) store.addTags(step.keys, step.removedTags)
                step.previousRating?.let { store.setRating(step.keys, it) }
            }
            mutableOutcome.value = AnnotationsOutcome(nextId++, AnnotationsOutcomeKind.Undone, steps.sumOf { it.keys.size }, canUndo = false)
        }
    }

    fun consumeOutcome(id: Long) {
        if (mutableOutcome.value?.id == id) mutableOutcome.value = null
    }

    fun observeItem(key: MediaKey): Flow<ItemAnnotationDetail> = store.observeItem(key)

    fun addTag(key: MediaKey, tag: String) {
        scope.launch { store.addTags(listOf(key), listOf(tag)) }
    }

    fun removeTag(key: MediaKey, tag: String) {
        scope.launch { store.removeTags(listOf(key), listOf(tag)) }
    }

    fun setRating(key: MediaKey, rating: Int) {
        scope.launch { store.setRating(listOf(key), rating) }
    }

    fun setDescription(key: MediaKey, description: String) {
        scope.launch { store.setDescription(key, description) }
    }
}
