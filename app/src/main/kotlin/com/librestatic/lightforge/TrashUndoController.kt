package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaAction
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the undo snackbar offers: the items an approved move-to-trash just took out of the library. */
data class TrashUndoOffer(val id: Long, val targets: List<MediaActionTarget>) {
    val count: Int get() = targets.size
}

/**
 * Collects the targets a Move to trash approves, chunk by chunk, and offers one undo window once
 * the action finishes. Folder clean-up of advanced storage mode is held back for that window and
 * runs only when it ends without an undo (expiry, or a newer offer replacing this one).
 */
class TrashUndoController(
    private val scope: CoroutineScope,
    private val windowMillis: Long = DefaultWindowMillis,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val cleanupScope: CoroutineScope = scope,
    private val cleanup: suspend (List<Pair<String, String>>) -> Unit,
) {
    private val pendingTargets = ArrayList<MediaActionTarget>()
    private val pendingParents = LinkedHashSet<Pair<String, String>>()
    private val mutableOffer = MutableStateFlow<TrashUndoOffer?>(null)
    private var offeredParents: List<Pair<String, String>> = emptyList()
    private var expiry: Job? = null
    private var nextId = 1L

    /** The offer currently inside its undo window, or null. */
    val offer: StateFlow<TrashUndoOffer?> = mutableOffer.asStateFlow()

    /** Records a chunk the system approved; other actions are ignored. */
    fun onChunkApproved(action: MediaAction, targets: List<MediaActionTarget>, parents: Collection<Pair<String, String>>) {
        if (action != MediaAction.Trash(true)) return
        pendingTargets += targets
        pendingParents += parents
    }

    /** Ends the in-progress action: whatever was approved becomes one offer. */
    fun onActionFinished() {
        if (pendingTargets.isEmpty()) {
            pendingParents.clear()
            return
        }
        expireNow()
        val offer = TrashUndoOffer(nextId++, pendingTargets.toList())
        offeredParents = pendingParents.toList()
        pendingTargets.clear()
        pendingParents.clear()
        mutableOffer.value = offer
    }

    /** Time spent queued behind other messages does not count against the undo window. */
    fun onShown(id: Long) {
        if (mutableOffer.value?.id != id || expiry != null) return
        expiry = scope.launch {
            delayFn(windowMillis)
            if (mutableOffer.value?.id == id) expireNow()
        }
    }

    /** Takes the offer back; its deferred clean-up is dropped and the targets are returned to restore. */
    fun undo(id: Long): List<MediaActionTarget>? {
        val offer = mutableOffer.value?.takeIf { it.id == id } ?: return null
        expiry?.cancel()
        expiry = null
        offeredParents = emptyList()
        mutableOffer.value = null
        return offer.targets
    }

    /** Closes the window without an undo and runs the deferred clean-up. */
    fun expireNow() {
        val parents = offeredParents
        val job = expiry
        expiry = null
        offeredParents = emptyList()
        mutableOffer.value = null
        job?.cancel()
        if (parents.isNotEmpty()) cleanupScope.launch { cleanup(parents) }
    }

    /** Finish both visible and partially approved moves when the screen owner goes away. */
    fun close() {
        offeredParents = (offeredParents + pendingParents).distinct()
        pendingParents.clear()
        pendingTargets.clear()
        expireNow()
    }

    companion object {
        const val DefaultWindowMillis = 6_000L
    }
}
