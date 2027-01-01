package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaAction
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrashUndoControllerTest {
    private val job = Job()
    private val cleaned = ArrayList<List<Pair<String, String>>>()
    private val closed = ArrayList<List<Long>>()
    private var gate = CompletableDeferred<Unit>()
    private val controller = TrashUndoController(
        scope = CoroutineScope(Dispatchers.Unconfined + job),
        delayFn = { gate.await() },
        onWindowClosed = { targets -> closed += targets.map { it.key.mediaStoreId } },
        cleanup = { cleaned += it },
    )

    @After fun tearDown() = job.cancel()

    private fun target(id: Long) = MediaActionTarget(MediaKey("external", id), MediaKind.Image)
    private val trash = MediaAction.Trash(true)

    @Test fun accumulatesAcrossChunksAndOffersOnlyWhenFinished() {
        controller.onChunkApproved(trash, listOf(target(1), target(2)), emptyList())
        assertNull(controller.offer.value)
        controller.onChunkApproved(trash, listOf(target(3)), emptyList())
        assertNull(controller.offer.value)
        controller.onActionFinished()
        assertEquals(listOf(target(1), target(2), target(3)), controller.offer.value?.targets)
        assertEquals(3, controller.offer.value?.count)
    }

    /** The offer is made at approval; the later end-of-action call must keep that same offer. */
    @Test fun secondFinishAfterEarlyOfferKeepsTheOffer() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val offer = controller.offer.value!!
        controller.onActionFinished()
        assertEquals(offer, controller.offer.value)
        assertEquals(listOf(target(1)), controller.undo(offer.id))
        assertEquals(emptyList<List<Pair<String, String>>>(), cleaned)
    }

    @Test fun otherActionsNeverOffer() {
        controller.onChunkApproved(MediaAction.Trash(false), listOf(target(1)), listOf("v" to "a/"))
        controller.onChunkApproved(MediaAction.Delete, listOf(target(2)), listOf("v" to "b/"))
        controller.onChunkApproved(MediaAction.Favorite(true), listOf(target(3)), emptyList())
        controller.onActionFinished()
        assertNull(controller.offer.value)
    }

    @Test fun finishingWithoutApprovalsOffersNothing() {
        controller.onActionFinished()
        assertNull(controller.offer.value)
    }

    @Test fun undoReturnsTargetsAndCancelsDeferredCleanup() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val offer = controller.offer.value!!
        assertEquals(listOf(target(1)), controller.undo(offer.id))
        assertNull(controller.offer.value)
        gate.complete(Unit)
        assertEquals(emptyList<Any>(), cleaned)
    }

    @Test fun windowClosesOnceOnExpiryOrReplacementButNotOnUndo() {
        controller.onChunkApproved(trash, listOf(target(1)), emptyList())
        controller.onActionFinished()
        controller.onChunkApproved(trash, listOf(target(2)), emptyList())
        controller.onActionFinished()
        assertEquals(listOf(listOf(1L)), closed)
        controller.undo(controller.offer.value!!.id)
        controller.onChunkApproved(trash, listOf(target(3)), emptyList())
        controller.onActionFinished()
        gate.complete(Unit)
        assertEquals(listOf(listOf(1L), listOf(3L)), closed)
    }

    @Test fun staleUndoIsIgnored() {
        controller.onChunkApproved(trash, listOf(target(1)), emptyList())
        controller.onActionFinished()
        assertNull(controller.undo(999))
        assertNotNull(controller.offer.value)
    }

    @Test fun expiryRunsDeferredCleanupOnce() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onChunkApproved(trash, listOf(target(2)), listOf("v" to "a/", "v" to "b/"))
        controller.onActionFinished()
        assertEquals(emptyList<Any>(), cleaned)
        gate.complete(Unit)
        assertNull(controller.offer.value)
        assertEquals(listOf(listOf("v" to "a/", "v" to "b/")), cleaned)
    }

    @Test fun newerOfferReplacesOlderAndCommitsItsCleanup() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val first = controller.offer.value!!
        gate = CompletableDeferred()
        controller.onChunkApproved(trash, listOf(target(2)), listOf("v" to "b/"))
        controller.onActionFinished()
        val second = controller.offer.value!!
        assertEquals(listOf(listOf("v" to "a/")), cleaned)
        assertNull(controller.undo(first.id))
        assertEquals(listOf(target(2)), controller.undo(second.id))
        assertEquals(1, cleaned.size)
    }
}
