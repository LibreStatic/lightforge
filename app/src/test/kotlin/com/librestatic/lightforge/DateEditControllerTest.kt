package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.DateEditBatch
import com.librestatic.lightforge.core.mediastore.DateEditSkipReason
import com.librestatic.lightforge.core.mediastore.DateEditWriteResult
import com.librestatic.lightforge.core.mediastore.ExifDateSnapshot
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.DateEditMode
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.photos.DateEditItemNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DateEditControllerTest {
    private val hour = 3_600_000L
    private val base = 1_700_000_000_000L

    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun target(id: Long, kind: MediaKind = MediaKind.Image) = MediaActionTarget(key(id), kind)
    private fun source(id: Long, mime: String = "image/jpeg", kind: MediaKind = MediaKind.Image, override: DateEditOverride? = null) =
        DateEditSource(key(id), kind, mime, "f$id", base + id * hour, override)

    private class FakeStore(val sources: List<DateEditSource>) : DateEditStore {
        val overrides = HashMap<MediaKey, Long>()
        val restored = HashMap<MediaKey, DateEditOverride?>()
        val refreshed = ArrayList<MediaKey>()
        override suspend fun sources(keys: List<MediaKey>) = sources.filter { it.key in keys }
        override suspend fun putOverride(key: MediaKey, millis: Long) { overrides[key] = millis }
        override suspend fun restoreOverride(key: MediaKey, previous: DateEditOverride?) { restored[key] = previous; overrides.remove(key) }
        override suspend fun refresh(key: MediaKey) { refreshed += key }
    }

    private class FakeFiles(val failing: Map<Long, DateEditSkipReason> = emptyMap()) : DateEditFiles {
        val applied = ArrayList<Pair<MediaKey, Long>>()
        val restoredFiles = ArrayList<MediaKey>()
        private fun snap(id: Long) = ExifDateSnapshot("orig$id", null, null, null, null, null)
        override suspend fun apply(key: MediaKey, kind: MediaKind, newMillis: Long): DateEditWriteResult {
            failing[key.mediaStoreId]?.let { return DateEditWriteResult.Failed(it) }
            applied += key to newMillis
            return DateEditWriteResult.Written(snap(key.mediaStoreId))
        }
        override suspend fun restore(key: MediaKey, kind: MediaKind, snapshot: ExifDateSnapshot): DateEditWriteResult {
            failing[key.mediaStoreId]?.let { return DateEditWriteResult.Failed(it) }
            restoredFiles += key
            return DateEditWriteResult.Written(snapshot)
        }
    }

    private class MemoryJournal : DateEditJournalPort {
        val batches = LinkedHashMap<String, DateEditBatch>()
        override fun write(batch: DateEditBatch) { batches[batch.id] = batch }
        override fun read(id: String) = batches[id]
        override fun latest() = batches.values.maxByOrNull { it.createdAtMillis }
        override fun delete(id: String) { batches.remove(id) }
    }

    private class FakeConsent : DateEditConsent {
        val requested = ArrayList<List<MediaActionTarget>>()
        var abandoned = 0
        override fun requestWrite(targets: List<MediaActionTarget>) { requested += targets }
        override fun abandon() { abandoned++ }
    }

    private class Rig(sources: List<DateEditSource>, failing: Map<Long, DateEditSkipReason> = emptyMap()) {
        val store = FakeStore(sources)
        val files = FakeFiles(failing)
        val journal = MemoryJournal()
        val consent = FakeConsent()
        var persisted: DateEditPending? = null
        val applied = ArrayList<Pair<MediaKey, Long>>()
        var cleared = 0
        private var ids = 0
        var clockMillis = 1_000L
        val controller = DateEditController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, files = files, journal = journal, consent = consent,
            zone = { ZoneId.of("UTC") },
            clock = { clockMillis++ },
            newId = { "batch-${++ids}" },
            persist = { persisted = it },
            restored = null,
            onApplied = { k, m -> applied += k to m },
            onBatchStarted = { cleared++ },
        )
    }

    private val plusOneHour = DateEditMode.Shift(0, 1, 0)

    @Test fun sheetItemsMarkVideosIndexOnlyAndUnsupportedFormatsSkipped() {
        val items = DateEditBatchLogic.sheetItems(
            listOf(source(1), source(2, "video/mp4", MediaKind.Video), source(3, "image/heic"), source(4, "image/png")),
        )
        assertEquals(
            listOf(DateEditItemNote.Normal, DateEditItemNote.IndexOnly, DateEditItemNote.WillSkip, DateEditItemNote.Normal),
            items.map { it.note },
        )
    }

    @Test fun buildGroupsItemsAndLeavesUnsupportedOut() {
        val built = DateEditBatchLogic.build(
            listOf(source(1), source(2, "video/mp4", MediaKind.Video), source(3, "image/heic")),
            plusOneHour, ZoneId.of("UTC"),
        )
        assertEquals(listOf(true, false), built.items.map { it.writesFile })
        assertEquals(1, built.unsupported)
        assertEquals(base + hour + hour, built.items[0].newMillis)
        assertEquals(listOf(null, null), built.journalEntries.map { it.snapshot })
    }

    @Test fun buildRecordsThePreviousOverrideForUndo() {
        val built = DateEditBatchLogic.build(
            listOf(source(1, override = DateEditOverride(5L, 6L))), plusOneHour, ZoneId.of("UTC"),
        )
        assertEquals(5L, built.journalEntries[0].previousTimelineSortMillis)
        assertEquals(6L, built.journalEntries[0].previousDateTakenMillis)
    }

    @Test fun applyJournalsBeforeConsentThenWritesEachApprovedFile() = runBlocking {
        val rig = Rig(listOf(source(1), source(2), source(3, "video/mp4", MediaKind.Video)))
        rig.controller.open(listOf(target(1), target(2), target(3, MediaKind.Video)))
        assertNotNull(rig.controller.sheet.value)
        rig.controller.apply(plusOneHour)
        // Journal exists, with no snapshot yet, before any file is touched; consent covers the files only.
        assertEquals(3, rig.journal.batches.getValue("batch-1").entries.size)
        assertEquals(listOf(listOf(target(1), target(2))), rig.consent.requested)
        assertEquals(1, rig.cleared)
        assertTrue(rig.controller.handlesWrite)
        assertTrue(rig.files.applied.isEmpty())

        assertTrue(rig.controller.onChunkApproved(listOf(target(1), target(2))))
        assertEquals(2, rig.files.applied.size)
        assertEquals(base + 2 * hour, rig.store.overrides[key(1)])
        // Index-only changes wait for the whole consent flow.
        assertNull(rig.store.overrides[key(3)])
        rig.controller.onActionComplete()

        assertEquals(base + 4 * hour, rig.store.overrides[key(3)])
        val outcome = rig.controller.outcome.value!!
        assertEquals(2, outcome.changed)
        assertEquals(1, outcome.indexOnly)
        assertEquals("batch-1", outcome.undoBatchId)
        assertFalse(rig.controller.handlesWrite)
        assertNull(rig.persisted)
        assertEquals(3, rig.journal.batches.getValue("batch-1").entries.size)
        assertEquals(3, rig.applied.size)
    }

    @Test fun aFailedFileKeepsItsDateEverywhereAndIsCountedWithItsReason() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)), failing = mapOf(2L to DateEditSkipReason.ReadOnly))
        rig.controller.open(listOf(target(1), target(2)))
        rig.controller.apply(plusOneHour)
        rig.controller.onChunkApproved(listOf(target(1), target(2)))
        rig.controller.onActionComplete()
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.changed)
        assertEquals(1, outcome.readOnly)
        assertNull(rig.store.overrides[key(2)])
        // Undo only covers what reached disk.
        assertEquals(listOf(key(1)), rig.journal.batches.getValue("batch-1").entries.map { it.key })
    }

    @Test fun aLocationAccessFailureIsCountedSeparatelyAndKeepsTheDate() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)), failing = mapOf(2L to DateEditSkipReason.LocationAccess))
        rig.controller.open(listOf(target(1), target(2)))
        rig.controller.apply(plusOneHour)
        rig.controller.onChunkApproved(listOf(target(1), target(2)))
        rig.controller.onActionComplete()
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.changed)
        assertEquals(1, outcome.locationAccess)
        assertEquals(0, outcome.ioError)
        assertNull(rig.store.overrides[key(2)])
    }

    @Test fun anAllUnsupportedSelectionReportsSkipsWithoutAskingForConsent() = runBlocking {
        val rig = Rig(listOf(source(1, "image/heic"), source(2, "image/gif")))
        rig.controller.open(listOf(target(1), target(2)))
        rig.controller.apply(plusOneHour)
        val outcome = rig.controller.outcome.value!!
        assertEquals(2, outcome.unsupported)
        assertNull(outcome.undoBatchId)
        assertTrue(rig.consent.requested.isEmpty())
        assertTrue(rig.journal.batches.isEmpty())
    }

    @Test fun videosOnlyNeedNoConsentAndFinishImmediately() = runBlocking {
        val rig = Rig(listOf(source(1, "video/mp4", MediaKind.Video)))
        rig.controller.open(listOf(target(1, MediaKind.Video)))
        rig.controller.apply(plusOneHour)
        assertTrue(rig.consent.requested.isEmpty())
        assertEquals(1, rig.controller.outcome.value!!.indexOnly)
        assertEquals(base + 2 * hour, rig.store.overrides[key(1)])
    }

    @Test fun decliningConsentChangesNothingAndDeletesTheJournal() = runBlocking {
        val rig = Rig(listOf(source(1), source(2, "video/mp4", MediaKind.Video)))
        rig.controller.open(listOf(target(1), target(2, MediaKind.Video)))
        rig.controller.apply(plusOneHour)
        rig.controller.onConsentDenied()
        assertTrue(rig.journal.batches.isEmpty())
        assertTrue(rig.store.overrides.isEmpty())
        assertNull(rig.controller.outcome.value)
        assertFalse(rig.controller.handlesWrite)
    }

    @Test fun cancellingMidBatchKeepsWrittenFilesAndOffersUndo() = runBlocking {
        val rig = Rig(listOf(source(1), source(2), source(3, "video/mp4", MediaKind.Video)))
        rig.controller.open(listOf(target(1), target(2), target(3, MediaKind.Video)))
        rig.controller.apply(plusOneHour)
        assertTrue(rig.controller.onChunkApproved(listOf(target(1))))
        rig.controller.cancel()
        // Idle (between chunks) so cancel ends the batch right away and drops the consent flow.
        assertEquals(1, rig.consent.abandoned)
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.changed)
        assertEquals(2, outcome.notChanged)
        assertEquals(0, outcome.indexOnly)
        assertEquals("batch-1", outcome.undoBatchId)
        assertNull(rig.store.overrides[key(3)])
        assertEquals(listOf(key(1)), rig.journal.batches.getValue("batch-1").entries.map { it.key })
    }

    @Test fun cancellingBeforeAnythingIsWrittenLeavesNoTrace() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.controller.open(listOf(target(1)))
        rig.controller.apply(plusOneHour)
        rig.controller.cancel()
        assertTrue(rig.journal.batches.isEmpty())
        assertNull(rig.controller.outcome.value)
        assertEquals(1, rig.consent.abandoned)
    }

    @Test fun undoRestoresFilesThenOverridesAndDeletesTheJournal() = runBlocking {
        val rig = Rig(listOf(
            source(1, override = DateEditOverride(7L, 8L)), source(2), source(3, "video/mp4", MediaKind.Video),
        ))
        rig.controller.open(listOf(target(1), target(2), target(3, MediaKind.Video)))
        rig.controller.apply(plusOneHour)
        rig.controller.onChunkApproved(listOf(target(1), target(2)))
        rig.controller.onActionComplete()

        rig.controller.undo("batch-1")
        assertEquals(listOf(target(1), target(2)), rig.consent.requested.last())
        assertTrue(rig.controller.progress.value!!.undo)
        rig.controller.onChunkApproved(listOf(target(1), target(2)))
        rig.controller.onActionComplete()

        assertEquals(listOf(key(1), key(2)), rig.files.restoredFiles)
        assertEquals(DateEditOverride(7L, 8L), rig.store.restored[key(1)])
        assertNull(rig.store.restored[key(2)])
        assertTrue(rig.store.restored.containsKey(key(3)))
        assertTrue(rig.journal.batches.isEmpty())
        val outcome = rig.controller.outcome.value!!
        assertEquals(DateEditOutcomeKind.Undone, outcome.kind)
        assertEquals(3, outcome.changed)
        assertNull(outcome.undoBatchId)
    }

    @Test fun deniedUndoConsentKeepsTheJournalForALaterAttempt() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.controller.open(listOf(target(1)))
        rig.controller.apply(plusOneHour)
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()
        rig.controller.undo("batch-1")
        rig.controller.onConsentDenied()
        assertEquals(1, rig.journal.batches.getValue("batch-1").entries.size)
        assertTrue(rig.files.restoredFiles.isEmpty())
        assertEquals("batch-1", rig.controller.outcome.value!!.undoBatchId)
    }

    @Test fun aNewBatchReplacesTheOlderJournal() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)))
        rig.controller.open(listOf(target(1)))
        rig.controller.apply(plusOneHour)
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()
        rig.controller.open(listOf(target(2)))
        rig.controller.apply(plusOneHour)
        assertEquals(setOf("batch-2"), rig.journal.batches.keys)
    }

    @Test fun anOrphanedRestoredBatchIsClosedSoLaterWritesAreNotMisrouted() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.controller.open(listOf(target(1)))
        rig.controller.apply(plusOneHour)
        val restored = rig.persisted
        val second = DateEditController(
            scope = CoroutineScope(Dispatchers.Unconfined), store = rig.store, files = rig.files, journal = rig.journal,
            consent = rig.consent, zone = { ZoneId.of("UTC") }, clock = { 1L }, newId = { "x" }, persist = {}, restored = restored,
        )
        assertTrue(second.handlesWrite)
        second.discardIfOrphaned(consentActive = false)
        assertFalse(second.handlesWrite)
        assertTrue(rig.journal.batches.isEmpty())
    }

    @Test fun invalidResultingDatesAreRejectedWithoutStartingABatch() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.controller.open(listOf(target(1)))
        rig.controller.apply(DateEditMode.Shift(-100_000, 0, 0))
        assertFalse(rig.controller.handlesWrite)
        assertTrue(rig.journal.batches.isEmpty())
    }
}
