package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerStackControllerTest {
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.Unconfined + job)
    private val calls = ArrayList<String>()
    private val moves = ArrayList<Long?>()
    private val notices = ArrayList<PhotoStackNotice>()
    private var gate: CompletableDeferred<Unit>? = null
    private var failure: Exception? = null

    private val edits = object : PhotoStackEdits {
        override suspend fun setMain(stackId: String, photo: MediaKey) = done("main:${photo.mediaStoreId}")
        override suspend fun remove(stackId: String, photo: MediaKey) = done("remove:${photo.mediaStoreId}")
        override suspend fun ungroup(stackId: String) = done("ungroup")

        private suspend fun done(call: String): PhotoStackUndo {
            gate?.await()
            failure?.let { throw it }
            calls += call
            return PhotoStackUndo { calls += "undo $call" }
        }
    }
    private val controller = ViewerStackController(scope, edits) { moveTo, _ -> moves += moveTo?.key?.mediaStoreId }
        .also { controller -> scope.launch { controller.notices.collect { notices += it } } }

    @After fun tearDown() = job.cancel()

    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun stack(vararg ids: Long) =
        ViewerStack("s", key(ids.first()), ids.map { TimelineMedia(key(it), MediaKind.Image, 1, it, 10, 10, 0) })

    @Test fun aNewMainPhotoKeepsThePhotoOnScreenAndCanBeUndone() {
        controller.setMain(stack(1, 2, 3), key(2))
        assertEquals(listOf("main:2"), calls)
        assertEquals(listOf<Long?>(null), moves)
        val notice = notices.single() as PhotoStackNotice.Changed
        assertEquals(PhotoStackChange.MainPhoto, notice.change)
        controller.undo(notice.undo)
        assertEquals(listOf("main:2", "undo main:2"), calls)
        assertEquals(2, moves.size)
        assertEquals(1, notices.size)
    }

    @Test fun theMainPhotoIsNotSetAgain() {
        controller.setMain(stack(1, 2), key(1))
        assertTrue(calls.isEmpty())
        assertTrue(notices.isEmpty())
    }

    @Test fun removingAPhotoGoesOnWithTheStack() {
        controller.remove(stack(1, 2, 3), key(2))
        controller.remove(stack(1, 2, 3), key(3))
        assertEquals(listOf<Long?>(3, 2), moves)
    }

    @Test fun removingOneOfTwoStaysOnThePhoto() {
        controller.remove(stack(1, 2), key(2))
        assertEquals(listOf<Long?>(null), moves)
    }

    @Test fun aSecondChangeWaitsForTheFirst() {
        val open = CompletableDeferred<Unit>()
        gate = open
        controller.ungroup(stack(1, 2, 3))
        assertTrue(controller.busy.value)
        controller.setMain(stack(1, 2, 3), key(3))
        open.complete(Unit)
        assertFalse(controller.busy.value)
        assertEquals(listOf("ungroup"), calls)
    }

    @Test fun aFailureIsToldAndTheViewerReadsTheStackAgain() {
        failure = IllegalStateException("changed")
        controller.ungroup(stack(1, 2))
        assertEquals(listOf<PhotoStackNotice>(PhotoStackNotice.Failed), notices)
        assertEquals(listOf<Long?>(null), moves)
        assertFalse(controller.busy.value)
    }
}
