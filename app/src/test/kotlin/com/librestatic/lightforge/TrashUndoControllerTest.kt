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
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashUndoControllerTest {
    private val job = Job()
    private val cleanupJob = Job()
    private val scope = CoroutineScope(Dispatchers.Unconfined + job)
    private val cleaned = ArrayList<List<Pair<String, String>>>()
    private var gate = CompletableDeferred<Unit>()
    private var delayCalls = 0
    private val delayWindows = ArrayList<Long>()

    private val delayFn: suspend (Long) -> Unit = { window ->
        delayCalls += 1
        delayWindows += window
        gate.await()
    }
    private val cleanup: suspend (List<Pair<String, String>>) -> Unit = { cleaned += it }
    private val controller = TrashUndoController(
        scope = scope,
        delayFn = delayFn,
        cleanup = cleanup,
    )

    private fun controllerWith(scope: CoroutineScope, cleanupScope: CoroutineScope) =
        TrashUndoController(
            scope = scope,
            cleanupScope = cleanupScope,
            delayFn = delayFn,
            cleanup = cleanup,
        )

    @After fun tearDown() {
        job.cancel()
        cleanupJob.cancel()
    }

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
        assertEquals(0, delayCalls)
    }

    @Test fun queuedOfferWaitsForShownBeforeStartingTheWindow() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val offer = controller.offer.value!!
        assertEquals(0, delayCalls)
        assertEquals(emptyList<List<Pair<String, String>>>(), cleaned)
        controller.onShown(offer.id)
        assertEquals(1, delayCalls)
        assertEquals(listOf(6_000L), delayWindows)
        assertEquals(emptyList<List<Pair<String, String>>>(), cleaned)
        gate.complete(Unit)
        assertNull(controller.offer.value)
        assertEquals(listOf(listOf("v" to "a/")), cleaned)
    }

    @Test fun staleShownIdIsIgnored() {
        controller.onChunkApproved(trash, listOf(target(1)), emptyList())
        controller.onActionFinished()
        val first = controller.offer.value!!
        controller.onShown(999)
        assertEquals(0, delayCalls)
        controller.onChunkApproved(trash, listOf(target(2)), emptyList())
        controller.onActionFinished()
        val second = controller.offer.value!!
        assertTrue(first.id != second.id)
        controller.onShown(first.id)
        assertEquals(0, delayCalls)
        controller.onShown(second.id)
        assertEquals(1, delayCalls)
        assertEquals(listOf(6_000L), delayWindows)
        controller.onShown(first.id)
        assertEquals(1, delayCalls)
    }

    @Test fun doubleOnShownStartsWindowOnlyOnce() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val offer = controller.offer.value!!
        controller.onShown(offer.id)
        controller.onShown(offer.id)
        assertEquals(1, delayCalls)
        assertEquals(listOf(6_000L), delayWindows)
        gate.complete(Unit)
        assertNull(controller.offer.value)
        assertEquals(listOf(listOf("v" to "a/")), cleaned)
        controller.onShown(offer.id)
        assertEquals(1, delayCalls)
    }

    @Test fun otherActionsNeverOffer() {
        controller.onChunkApproved(MediaAction.Trash(false), listOf(target(1)), listOf("v" to "a/"))
        controller.onChunkApproved(MediaAction.Delete, listOf(target(2)), listOf("v" to "b/"))
        controller.onChunkApproved(MediaAction.Favorite(true), listOf(target(3)), emptyList())
        controller.onActionFinished()
        assertNull(controller.offer.value)
        assertEquals(0, delayCalls)
    }

    @Test fun finishingWithoutApprovalsOffersNothing() {
        controller.onActionFinished()
        assertNull(controller.offer.value)
        assertEquals(0, delayCalls)
    }

    @Test fun undoReturnsTargetsAndCancelsDeferredCleanup() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val offer = controller.offer.value!!
        controller.onShown(offer.id)
        assertEquals(1, delayCalls)
        assertEquals(listOf(target(1)), controller.undo(offer.id))
        assertNull(controller.offer.value)
        gate.complete(Unit)
        assertEquals(emptyList<List<Pair<String, String>>>(), cleaned)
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
        assertEquals(emptyList<List<Pair<String, String>>>(), cleaned)
        controller.onShown(controller.offer.value!!.id)
        gate.complete(Unit)
        assertNull(controller.offer.value)
        assertEquals(listOf(listOf("v" to "a/", "v" to "b/")), cleaned)
    }

    @Test fun newerOfferReplacesOlderAndCommitsItsCleanup() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        val first = controller.offer.value!!
        controller.onShown(first.id)
        assertEquals(1, delayCalls)
        controller.onChunkApproved(trash, listOf(target(2)), listOf("v" to "b/"))
        controller.onActionFinished()
        val second = controller.offer.value!!
        assertEquals(listOf(listOf("v" to "a/")), cleaned)
        assertEquals(1, delayCalls)
        assertNull(controller.undo(first.id))
        assertEquals(listOf(target(2)), controller.undo(second.id))
        assertEquals(1, cleaned.size)
    }

    @Test fun offerCountsOnlyApprovedTargetsFromA1500ItemSelection() {
        val selected = (1L..1500L).map(::target)
        val approved = selected.take(1000)
        val rejected = selected.drop(1000)
        controller.onChunkApproved(trash, approved.take(500), listOf("v" to "a/"))
        controller.onChunkApproved(trash, approved.drop(500), listOf("v" to "b/"))
        controller.onActionFinished()
        val offer = controller.offer.value!!
        assertEquals(1000, offer.count)
        assertEquals(approved, offer.targets)
        assertTrue(offer.targets.none { it in rejected })
        assertEquals(approved, controller.undo(offer.id))
    }

    @Test fun closeCommitsPendingAndOfferedParents() {
        controller.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        controller.onActionFinished()
        controller.onChunkApproved(trash, listOf(target(2)), listOf("v" to "b/"))
        assertEquals(emptyList<List<Pair<String, String>>>(), cleaned)
        controller.close()
        assertNull(controller.offer.value)
        assertEquals(setOf("v" to "a/", "v" to "b/"), cleaned.flatten().toSet())
        assertEquals(2, cleaned.flatten().size)
        controller.close()
        assertEquals(2, cleaned.flatten().size)
    }

    @Test fun closeAfterScopeCancellationStillCleansThroughCleanupScope() {
        val mainJob = Job()
        val cleanupScope = CoroutineScope(Dispatchers.Unconfined + cleanupJob)
        val isolated = controllerWith(CoroutineScope(Dispatchers.Unconfined + mainJob), cleanupScope)
        isolated.onChunkApproved(trash, listOf(target(1)), listOf("v" to "a/"))
        isolated.onActionFinished()
        val offer = isolated.offer.value!!
        isolated.onShown(offer.id)
        assertEquals(1, delayCalls)
        isolated.onChunkApproved(trash, listOf(target(2)), listOf("v" to "b/"))
        mainJob.cancel()
        isolated.close()
        assertNull(isolated.offer.value)
        assertEquals(setOf("v" to "a/", "v" to "b/"), cleaned.flatten().toSet())
        assertEquals(2, cleaned.flatten().size)
        gate.complete(Unit)
        assertEquals(2, cleaned.flatten().size)
    }
}
