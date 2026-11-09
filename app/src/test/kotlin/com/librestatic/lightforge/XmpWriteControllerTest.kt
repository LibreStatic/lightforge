package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.mediastore.XmpAnnotations
import com.librestatic.lightforge.core.mediastore.XmpEditBatch
import com.librestatic.lightforge.core.mediastore.XmpSkipReason
import com.librestatic.lightforge.core.mediastore.XmpWriteResult
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Dispatchers.Unconfined
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XmpWriteControllerTest {
    private fun key(id: Long) = MediaKey("external_primary", id)

    private class Store(val mimes: Map<MediaKey, String>) : XmpWriteStore {
        val refreshed = mutableListOf<MediaKey>()
        override suspend fun targets(keys: List<MediaKey>) = keys.mapNotNull { k -> mimes[k]?.let { XmpTarget(k, it) } }
        override suspend fun annotationsOf(key: MediaKey) = XmpAnnotations(3, listOf("t"), "d")
        override suspend fun refresh(key: MediaKey) { refreshed += key }
    }

    private class Files(val results: Map<MediaKey, XmpWriteResult> = emptyMap()) : XmpWriteFiles {
        val written = mutableListOf<MediaKey>()
        val restored = mutableListOf<Pair<MediaKey, ByteArray?>>()
        override suspend fun write(key: MediaKey, annotations: XmpAnnotations): XmpWriteResult {
            written += key
            return results[key] ?: XmpWriteResult.Written(if (key.mediaStoreId == 1L) "old".toByteArray() else null)
        }
        override suspend fun restore(key: MediaKey, previousPacket: ByteArray?): XmpWriteResult {
            restored += key to previousPacket
            return XmpWriteResult.Written(null)
        }
    }

    private class Journal : XmpJournalPort {
        val batches = mutableMapOf<String, XmpEditBatch>()
        override fun write(batch: XmpEditBatch) { batches[batch.id] = batch }
        override fun read(id: String) = batches[id]
        override fun delete(id: String) { batches.remove(id) }
    }

    private class Consent : DateEditConsent {
        var requested: List<MediaActionTarget> = emptyList()
        var abandoned = 0
        override fun requestWrite(targets: List<MediaActionTarget>) { requested = targets }
        override fun abandon() { abandoned++ }
    }

    private class Rig(mimes: Map<MediaKey, String>, files: Files = Files(), var busy: Boolean = false) {
        val store = Store(mimes)
        val files = files
        val journal = Journal()
        val consent = Consent()
        var ids = 0
        val controller = XmpWriteController(
            CoroutineScope(Unconfined), store, files, journal, consent,
            clock = { 100L }, newId = { "batch-${ids++}" }, busy = { busy },
        )
    }

    private val mimes = mapOf(key(1) to "image/jpeg", key(2) to "image/jpeg", key(3) to "image/png", key(4) to "video/mp4")

    @Test fun nothingIsWrittenBeforeTheUserConfirmsAndNonJpegIsCounted() = runBlocking {
        val rig = Rig(mimes)
        rig.controller.request(listOf(key(1), key(2), key(3), key(4)))
        assertEquals(XmpConfirmState(listOf(key(1), key(2)), 2), rig.controller.confirm.value)
        assertTrue(rig.consent.requested.isEmpty() && rig.files.written.isEmpty())
        rig.controller.dismissConfirm()
        assertNull(rig.controller.confirm.value)
        assertFalse(rig.controller.handlesWrite)
    }

    @Test fun onlyNonJpegSelectedReportsNothingEligibleWithoutAskingForConsent() = runBlocking {
        val rig = Rig(mimes)
        rig.controller.request(listOf(key(3)))
        assertNull(rig.controller.confirm.value)
        assertEquals(1, rig.controller.outcome.value!!.skippedFormat)
        assertTrue(rig.consent.requested.isEmpty())
    }

    @Test fun confirmedBatchWritesJournalsAndOffersUndo() = runBlocking {
        val rig = Rig(mimes)
        rig.controller.request(listOf(key(1), key(2), key(3)))
        rig.controller.confirmWrite()
        assertEquals(listOf(key(1), key(2)), rig.consent.requested.map { it.key })
        assertTrue(rig.controller.handlesWrite)
        assertTrue(rig.controller.onChunkApproved(rig.consent.requested))
        rig.controller.onActionComplete()
        val outcome = rig.controller.outcome.value!!
        assertEquals(2, outcome.changed)
        assertEquals(1, outcome.skippedFormat)
        assertEquals("batch-0", outcome.undoBatchId)
        assertEquals(listOf(key(1), key(2)), rig.store.refreshed)
        val journaled = rig.journal.batches.getValue("batch-0").entries
        assertArrayEquals("old".toByteArray(), journaled.first { it.key == key(1) }.previousPacket)
        assertNull(journaled.first { it.key == key(2) }.previousPacket)
        assertFalse(rig.controller.handlesWrite)
    }

    @Test fun undoRestoresPreviousPacketsAndClearsTheJournal() = runBlocking {
        val rig = Rig(mimes)
        rig.controller.request(listOf(key(1), key(2)))
        rig.controller.confirmWrite()
        rig.controller.onChunkApproved(rig.consent.requested)
        rig.controller.onActionComplete()
        rig.controller.undo("batch-0")
        assertTrue(rig.controller.handlesWrite)
        rig.controller.onChunkApproved(rig.consent.requested)
        rig.controller.onActionComplete()
        assertEquals(setOf(key(1), key(2)), rig.files.restored.map { it.first }.toSet())
        assertArrayEquals("old".toByteArray(), rig.files.restored.first { it.first == key(1) }.second)
        assertNull(rig.files.restored.first { it.first == key(2) }.second)
        assertEquals(XmpOutcomeKind.Undone, rig.controller.outcome.value!!.kind)
        assertNull(rig.controller.outcome.value!!.undoBatchId)
        assertNull(rig.journal.read("batch-0"))
    }

    @Test fun refusedAndFailedFilesAreCountedAndNotJournaled() = runBlocking {
        val files = Files(mapOf(
            key(1) to XmpWriteResult.Skipped(XmpSkipReason.ExtendedXmp),
            key(2) to XmpWriteResult.Skipped(XmpSkipReason.IoError),
        ))
        val rig = Rig(mimes, files)
        rig.controller.request(listOf(key(1), key(2)))
        rig.controller.confirmWrite()
        rig.controller.onChunkApproved(rig.consent.requested)
        rig.controller.onActionComplete()
        val outcome = rig.controller.outcome.value!!
        assertEquals(0, outcome.changed)
        assertEquals(1, outcome.skippedFormat)
        assertEquals(1, outcome.failed)
        assertNull(outcome.undoBatchId)
        assertTrue(rig.journal.batches.isEmpty())
    }

    @Test fun deniedConsentKeepsNothingAndReportsNothingWhenNoFileWasTouched() = runBlocking {
        val rig = Rig(mimes)
        rig.controller.request(listOf(key(1)))
        rig.controller.confirmWrite()
        rig.controller.onConsentDenied()
        assertFalse(rig.controller.handlesWrite)
        assertTrue(rig.files.written.isEmpty())
        assertNull(rig.controller.outcome.value)
    }

    @Test fun cancelBeforeTheFirstChunkAbandonsTheConsentFlow() = runBlocking {
        val rig = Rig(mimes)
        rig.controller.request(listOf(key(1)))
        rig.controller.confirmWrite()
        rig.controller.cancel()
        assertEquals(1, rig.consent.abandoned)
        assertFalse(rig.controller.handlesWrite)
    }

    @Test fun anotherBatchOwningWriteConsentBlocksRequests() = runBlocking {
        val rig = Rig(mimes, busy = true)
        rig.controller.request(listOf(key(1)))
        assertNull(rig.controller.confirm.value)
        assertNotNull(rig)
    }
}
