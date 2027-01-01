package com.librestatic.lightforge

import android.util.Log
import com.librestatic.lightforge.core.data.GalleryPhotoStackRepository
import com.librestatic.lightforge.core.data.PhotoStackChanged
import com.librestatic.lightforge.core.data.PhotoStackSnapshot
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.feature.viewer.viewerNeighbourAfterRemoval
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Puts a stack back as it was before one change. */
internal fun interface PhotoStackUndo {
    suspend fun undo()
}

/** The changes the viewer makes to a stack. They only touch the grouping, never the photos. */
internal interface PhotoStackEdits {
    suspend fun setMain(stackId: String, photo: MediaKey): PhotoStackUndo
    suspend fun remove(stackId: String, photo: MediaKey): PhotoStackUndo
    suspend fun ungroup(stackId: String): PhotoStackUndo
}

/** Edits against the stack as it is now, so a change made elsewhere since the viewer opened is not a conflict. */
internal class GalleryPhotoStackEdits(
    private val repository: () -> GalleryPhotoStackRepository?,
) : PhotoStackEdits {
    override suspend fun setMain(stackId: String, photo: MediaKey) =
        edit(stackId) { repository, before -> repository.setCover(stackId, before.revision, photo) }

    override suspend fun remove(stackId: String, photo: MediaKey) =
        edit(stackId) { repository, before -> repository.separate(stackId, before.revision, photo) }

    override suspend fun ungroup(stackId: String) =
        edit(stackId) { repository, before -> repository.dissolve(stackId, before.revision) }

    private suspend fun edit(
        stackId: String,
        change: suspend (GalleryPhotoStackRepository, PhotoStackSnapshot) -> Unit,
    ): PhotoStackUndo {
        val active = repository() ?: throw PhotoStackChanged()
        val before = active.snapshot(stackId) ?: throw PhotoStackChanged()
        change(active, before)
        return PhotoStackUndo { active.restore(before) }
    }
}

internal enum class PhotoStackChange { MainPhoto, Removed, Ungrouped }

/** What the person is told about a stack, in a snackbar. */
internal sealed interface PhotoStackNotice {
    data class Changed(val change: PhotoStackChange, val undo: PhotoStackUndo) : PhotoStackNotice
    data class Created(val stackId: String, val count: Int) : PhotoStackNotice
    data object CreateFailed : PhotoStackNotice
    data object Failed : PhotoStackNotice
    data object Unavailable : PhotoStackNotice
}

/**
 * Runs the viewer's changes to a stack one at a time. After each one [onChanged] receives the photo the viewer
 * should move to, or null to stay on the one it shows.
 */
internal class ViewerStackController(
    private val scope: CoroutineScope,
    private val edits: PhotoStackEdits,
    private val onChanged: (moveTo: TimelineMedia?, from: MediaKey?) -> Unit,
) {
    private val mutableBusy = MutableStateFlow(false)
    val busy = mutableBusy.asStateFlow()
    private val mutableNotices = MutableSharedFlow<PhotoStackNotice>(extraBufferCapacity = 8)
    val notices = mutableNotices.asSharedFlow()

    fun setMain(stack: ViewerStack, photo: MediaKey) {
        if (photo == stack.main) return
        change(PhotoStackChange.MainPhoto) { edits.setMain(stack.id, photo) }
    }

    /** The viewer goes on with the stack while there is one; two photos minus one is no stack, so it stays. */
    fun remove(stack: ViewerStack, photo: MediaKey) {
        val next = if (stack.photos.size > 2) viewerNeighbourAfterRemoval(emptyList(), stack, photo) else null
        change(PhotoStackChange.Removed, moveTo = next, from = photo) { edits.remove(stack.id, photo) }
    }

    fun ungroup(stack: ViewerStack) = change(PhotoStackChange.Ungrouped) { edits.ungroup(stack.id) }

    fun undo(undo: PhotoStackUndo) = runEdit {
        undo.undo()
        onChanged(null, null)
    }

    fun notify(notice: PhotoStackNotice) {
        mutableNotices.tryEmit(notice)
    }

    private fun change(
        kind: PhotoStackChange,
        moveTo: TimelineMedia? = null,
        from: MediaKey? = null,
        edit: suspend () -> PhotoStackUndo,
    ) = runEdit {
        val undo = edit()
        onChanged(moveTo, from)
        notify(PhotoStackNotice.Changed(kind, undo))
    }

    private fun runEdit(block: suspend () -> Unit) {
        if (!mutableBusy.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                runCatching { Log.w("PhotoStacks", "A change to a stack failed", failure) }
                // The stack may be different from what the viewer shows.
                onChanged(null, null)
                notify(PhotoStackNotice.Failed)
            } finally {
                mutableBusy.value = false
            }
        }
    }
}
