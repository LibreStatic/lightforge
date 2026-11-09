package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.GeoEditBatch
import com.librestatic.lightforge.core.mediastore.GeoEditFailReason
import com.librestatic.lightforge.core.mediastore.GeoEditWriteResult
import com.librestatic.lightforge.core.mediastore.GpsSnapshot
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.GeoCoordinate
import com.librestatic.lightforge.core.model.GeoEditMode
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.feature.places.LibraryPlace
import com.librestatic.lightforge.feature.places.RecentPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoEditControllerTest {
    private val paris = GeoCoordinate(48.8566, 2.3522)
    private val madrid = GeoCoordinate(40.5, -3.0)

    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun target(id: Long, kind: MediaKind = MediaKind.Image) = MediaActionTarget(key(id), kind)
    private fun source(id: Long, mime: String = "image/jpeg", kind: MediaKind = MediaKind.Image, location: GeoCoordinate? = null) =
        GeoEditSource(key(id), kind, mime, "f$id", location)

    /** What a file held before the edit: Madrid in EXIF form. */
    private val madridSnapshot = GpsSnapshot(mapOf(
        "GPSLatitude" to "40/1,30/1,0/1", "GPSLatitudeRef" to "N",
        "GPSLongitude" to "3/1,0/1,0/1", "GPSLongitudeRef" to "W",
    ))

    private class FakeStore(val sources: List<GeoEditSource>) : GeoEditStore {
        /** Last location the index was told about, per item (null value = removed). */
        val locations = HashMap<MediaKey, GeoCoordinate?>()
        val fileWrites = ArrayList<MediaKey>()
        val recents = ArrayList<GeoCoordinate>()
        override suspend fun sources(keys: List<MediaKey>) = sources.filter { it.key in keys }
        override suspend fun setLocation(key: MediaKey, kind: MediaKind, coordinate: GeoCoordinate?, fileWritten: Boolean) {
            locations[key] = coordinate
            if (fileWritten) fileWrites += key
        }
        override suspend fun libraryPlaces() = listOf(LibraryPlace("Paris", 48.85, 2.35, 3))
        override fun recents() = emptyList<RecentPlace>()
        override suspend fun rememberRecent(coordinate: GeoCoordinate) { recents += coordinate }
    }

    private inner class FakeFiles(val failing: Map<Long, GeoEditFailReason> = emptyMap(), val original: GpsSnapshot) : GeoEditFiles {
        val applied = ArrayList<Pair<MediaKey, GeoCoordinate?>>()
        val restoredFiles = ArrayList<MediaKey>()
        override suspend fun apply(key: MediaKey, kind: MediaKind, coordinate: GeoCoordinate?): GeoEditWriteResult {
            failing[key.mediaStoreId]?.let { return GeoEditWriteResult.Failed(it) }
            applied += key to coordinate
            return GeoEditWriteResult.Written(original)
        }
        override suspend fun restore(key: MediaKey, kind: MediaKind, snapshot: GpsSnapshot): GeoEditWriteResult {
            failing[key.mediaStoreId]?.let { return GeoEditWriteResult.Failed(it) }
            restoredFiles += key
            return GeoEditWriteResult.Written(GpsSnapshot.Empty)
        }
    }

    private class MemoryJournal : GeoEditJournalPort {
        val batches = LinkedHashMap<String, GeoEditBatch>()
        override fun write(batch: GeoEditBatch) { batches[batch.id] = batch }
        override fun read(id: String) = batches[id]
        override fun latest() = batches.values.maxByOrNull { it.createdAtMillis }
        override fun delete(id: String) { batches.remove(id) }
    }

    private class FakeConsent : GeoEditConsent {
        val requested = ArrayList<List<MediaActionTarget>>()
        var abandoned = 0
        override fun requestWrite(targets: List<MediaActionTarget>) { requested += targets }
        override fun abandon() { abandoned++ }
    }

    private inner class Rig(
        sources: List<GeoEditSource>,
        failing: Map<Long, GeoEditFailReason> = emptyMap(),
        original: GpsSnapshot = GpsSnapshot.Empty,
    ) {
        val store = FakeStore(sources)
        val files = FakeFiles(failing, original)
        val journal = MemoryJournal()
        val consent = FakeConsent()
        var persisted: GeoEditPending? = null
        var cleared = 0
        private var ids = 0
        var clockMillis = 1_000L
        val controller = GeoEditController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            store = store, files = files, journal = journal, consent = consent,
            clock = { clockMillis++ },
            newId = { "batch-${++ids}" },
            persist = { persisted = it },
            restored = null,
            onBatchStarted = { cleared++ },
        )

        fun pick(vararg targets: MediaActionTarget, mode: GeoEditMode = GeoEditMode.Set(paris)) {
            controller.open(targets.toList())
            controller.choose(mode)
            controller.apply()
        }
    }

    @Test fun openingShowsThePickerWithLibraryPlacesAndTheExistingLocation() = runBlocking {
        val rig = Rig(listOf(source(1, location = madrid), source(2)))
        rig.controller.open(listOf(target(1), target(2)))
        val picker = rig.controller.picker.value!!
        assertEquals(2, picker.itemCount)
        assertTrue(picker.canRemove)
        assertEquals(madrid, picker.initial)
        assertEquals("Paris", picker.libraryPlaces.single().label)
    }

    @Test fun removalIsOnlyOfferedWhenSomeItemHasALocation() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.controller.open(listOf(target(1)))
        assertFalse(rig.controller.picker.value!!.canRemove)
    }

    @Test fun choosingShowsTheSummaryBeforeAnyFileChanges() = runBlocking {
        val rig = Rig(listOf(source(1, location = madrid), source(2), source(3, "video/mp4", MediaKind.Video), source(4, "image/heic")))
        rig.controller.open(listOf(target(1), target(2), target(3, MediaKind.Video), target(4)))
        rig.controller.choose(GeoEditMode.Set(paris))
        assertNull(rig.controller.picker.value)
        val summary = rig.controller.confirm.value!!.summary
        assertEquals(2, summary.exifCount)
        assertEquals(1, summary.indexOnlyCount)
        assertEquals(1, summary.skippedCount)
        assertEquals(1, summary.overwrittenCount)
        assertTrue(rig.journal.batches.isEmpty())
        assertTrue(rig.consent.requested.isEmpty())
    }

    @Test fun backReturnsToThePickerAndDismissClosesEverything() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.controller.open(listOf(target(1)))
        rig.controller.choose(GeoEditMode.Set(paris))
        rig.controller.backToPicker()
        assertNull(rig.controller.confirm.value)
        assertNotNull(rig.controller.picker.value)
        rig.controller.dismiss()
        assertNull(rig.controller.picker.value)
        assertFalse(rig.controller.handlesWrite)
    }

    @Test fun applyJournalsBeforeConsentThenWritesEachApprovedFileAndIndexesVideosAtTheEnd() = runBlocking {
        val rig = Rig(listOf(source(1), source(2), source(3, "video/mp4", MediaKind.Video)), original = madridSnapshot)
        rig.pick(target(1), target(2), target(3, MediaKind.Video))
        // Journal exists, with no snapshot yet, before any file is touched; consent covers the files only.
        assertEquals(3, rig.journal.batches.getValue("batch-1").entries.size)
        assertEquals(listOf(listOf(target(1), target(2))), rig.consent.requested)
        assertEquals(1, rig.cleared)
        assertTrue(rig.controller.handlesWrite)
        assertTrue(rig.files.applied.isEmpty())

        assertTrue(rig.controller.onChunkApproved(listOf(target(1), target(2))))
        assertEquals(2, rig.files.applied.size)
        assertEquals(paris, rig.store.locations[key(1)])
        assertEquals(listOf(key(1), key(2)), rig.store.fileWrites)
        // Index-only changes wait for the whole consent flow.
        assertFalse(rig.store.locations.containsKey(key(3)))
        rig.controller.onActionComplete()

        assertEquals(paris, rig.store.locations[key(3)])
        val outcome = rig.controller.outcome.value!!
        assertEquals(2, outcome.changed)
        assertEquals(1, outcome.indexOnly)
        assertEquals("batch-1", outcome.undoBatchId)
        assertFalse(rig.controller.handlesWrite)
        assertNull(rig.persisted)
        assertEquals(listOf(paris), rig.store.recents)
        // The journal learned the original of every written file.
        val entries = rig.journal.batches.getValue("batch-1").entries
        assertEquals(madridSnapshot, entries[0].snapshot)
        assertNull(entries[2].snapshot)
    }

    @Test fun aLocationAccessFailureIsCountedSeparatelyAndKeepsTheLocation() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)), failing = mapOf(2L to GeoEditFailReason.LocationAccess))
        rig.pick(target(1), target(2))
        rig.controller.onChunkApproved(listOf(target(1), target(2)))
        rig.controller.onActionComplete()
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.changed)
        assertEquals(1, outcome.locationAccess)
        assertEquals(0, outcome.ioError)
        assertFalse(rig.store.locations.containsKey(key(2)))
    }

    @Test fun aFailedFileKeepsItsLocationEverywhereAndIsCountedWithItsReason() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)), failing = mapOf(2L to GeoEditFailReason.ReadOnly))
        rig.pick(target(1), target(2))
        rig.controller.onChunkApproved(listOf(target(1), target(2)))
        rig.controller.onActionComplete()
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.changed)
        assertEquals(1, outcome.readOnly)
        assertFalse(rig.store.locations.containsKey(key(2)))
        // Undo only covers what reached disk.
        assertEquals(listOf(key(1)), rig.journal.batches.getValue("batch-1").entries.map { it.key })
    }

    @Test fun anAllUnsupportedSelectionReportsSkipsWithoutAskingForConsent() = runBlocking {
        val rig = Rig(listOf(source(1, "image/heic"), source(2, "image/gif")))
        rig.pick(target(1), target(2))
        val outcome = rig.controller.outcome.value!!
        assertEquals(2, outcome.unsupported)
        assertNull(outcome.undoBatchId)
        assertTrue(rig.consent.requested.isEmpty())
        assertTrue(rig.journal.batches.isEmpty())
    }

    @Test fun videosOnlyNeedNoConsentAndAreSavedInTheLibraryOnly() = runBlocking {
        val rig = Rig(listOf(source(1, "video/mp4", MediaKind.Video)))
        rig.pick(target(1, MediaKind.Video))
        assertTrue(rig.consent.requested.isEmpty())
        assertTrue(rig.files.applied.isEmpty())
        assertEquals(1, rig.controller.outcome.value!!.indexOnly)
        assertEquals(paris, rig.store.locations[key(1)])
        assertTrue(rig.store.fileWrites.isEmpty())
    }

    @Test fun decliningConsentChangesNothingAndDeletesTheJournal() = runBlocking {
        val rig = Rig(listOf(source(1), source(2, "video/mp4", MediaKind.Video)))
        rig.pick(target(1), target(2, MediaKind.Video))
        rig.controller.onConsentDenied()
        assertTrue(rig.journal.batches.isEmpty())
        assertTrue(rig.store.locations.isEmpty())
        assertNull(rig.controller.outcome.value)
        assertFalse(rig.controller.handlesWrite)
    }

    @Test fun cancellingMidBatchKeepsWrittenFilesAndOffersUndo() = runBlocking {
        val rig = Rig(listOf(source(1), source(2), source(3, "video/mp4", MediaKind.Video)))
        rig.pick(target(1), target(2), target(3, MediaKind.Video))
        assertTrue(rig.controller.onChunkApproved(listOf(target(1))))
        rig.controller.cancel()
        assertEquals(1, rig.consent.abandoned)
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.changed)
        assertEquals(2, outcome.notChanged)
        assertEquals(0, outcome.indexOnly)
        assertEquals("batch-1", outcome.undoBatchId)
        assertFalse(rig.store.locations.containsKey(key(3)))
        assertEquals(listOf(key(1)), rig.journal.batches.getValue("batch-1").entries.map { it.key })
    }

    @Test fun cancellingBeforeAnythingIsWrittenLeavesNoTrace() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.pick(target(1))
        rig.controller.cancel()
        assertTrue(rig.journal.batches.isEmpty())
        assertNull(rig.controller.outcome.value)
        assertEquals(1, rig.consent.abandoned)
    }

    @Test fun undoPutsTheFilesBackAndRestoresTheIndexFromTheSnapshotAndTheVideoOverride() = runBlocking {
        val rig = Rig(
            listOf(source(1, location = madrid), source(2, "video/mp4", MediaKind.Video, madrid)),
            original = madridSnapshot,
        )
        rig.pick(target(1), target(2, MediaKind.Video))
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()
        assertEquals(paris, rig.store.locations[key(1)])
        assertEquals(paris, rig.store.locations[key(2)])

        rig.controller.undo("batch-1")
        assertEquals(listOf(target(1)), rig.consent.requested.last())
        assertTrue(rig.controller.progress.value!!.undo)
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()

        assertEquals(listOf(key(1)), rig.files.restoredFiles)
        // The file's own snapshot decides what the index shows again; the video goes back to its previous override.
        assertEquals(madrid, rig.store.locations[key(1)])
        assertEquals(madrid, rig.store.locations[key(2)])
        assertTrue(rig.journal.batches.isEmpty())
        val outcome = rig.controller.outcome.value!!
        assertEquals(GeoEditOutcomeKind.Undone, outcome.kind)
        assertEquals(2, outcome.changed)
        assertNull(outcome.undoBatchId)
    }

    @Test fun undoingARemovalOfAVideoWithNoPreviousLocationClearsItsOverride() = runBlocking {
        val rig = Rig(listOf(source(1, "video/mp4", MediaKind.Video)))
        rig.pick(target(1, MediaKind.Video))
        rig.controller.undo("batch-1")
        assertTrue(rig.store.locations.containsKey(key(1)))
        assertNull(rig.store.locations[key(1)])
        assertTrue(rig.journal.batches.isEmpty())
    }

    @Test fun deniedUndoConsentKeepsTheJournalForALaterAttempt() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.pick(target(1))
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()
        rig.controller.undo("batch-1")
        rig.controller.onConsentDenied()
        assertEquals(1, rig.journal.batches.getValue("batch-1").entries.size)
        assertTrue(rig.files.restoredFiles.isEmpty())
        assertEquals("batch-1", rig.controller.outcome.value!!.undoBatchId)
    }

    @Test fun removingFromItemsWithoutALocationReportsNothingToChange() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)))
        rig.pick(target(1), target(2), mode = GeoEditMode.Remove)
        val outcome = rig.controller.outcome.value!!
        assertEquals(2, outcome.notChanged)
        assertEquals(0, outcome.removed)
        assertNull(outcome.undoBatchId)
        assertTrue(rig.consent.requested.isEmpty())
        assertTrue(rig.journal.batches.isEmpty())
        assertTrue(rig.store.recents.isEmpty())
    }

    @Test fun removalOnlyTouchesItemsThatHaveALocationAndIsUndoable() = runBlocking {
        val rig = Rig(listOf(source(1, location = madrid), source(2)), original = madridSnapshot)
        rig.pick(target(1), target(2), mode = GeoEditMode.Remove)
        assertEquals(listOf(listOf(target(1))), rig.consent.requested)
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()
        assertEquals(listOf(key(1) to null), rig.files.applied)
        assertNull(rig.store.locations[key(1)])
        val outcome = rig.controller.outcome.value!!
        assertEquals(1, outcome.removed)
        assertEquals(0, outcome.changed)
        assertEquals(1, outcome.notChanged)
        assertEquals("batch-1", outcome.undoBatchId)
    }

    @Test fun aNewBatchReplacesTheOlderJournal() = runBlocking {
        val rig = Rig(listOf(source(1), source(2)))
        rig.pick(target(1))
        rig.controller.onChunkApproved(listOf(target(1)))
        rig.controller.onActionComplete()
        rig.pick(target(2))
        assertEquals(setOf("batch-2"), rig.journal.batches.keys)
    }

    @Test fun anOrphanedRestoredBatchIsClosedSoLaterWritesAreNotMisrouted() = runBlocking {
        val rig = Rig(listOf(source(1)))
        rig.pick(target(1))
        val restored = rig.persisted
        val second = GeoEditController(
            scope = CoroutineScope(Dispatchers.Unconfined), store = rig.store, files = rig.files, journal = rig.journal,
            consent = rig.consent, clock = { 1L }, newId = { "x" }, persist = {}, restored = restored,
        )
        assertTrue(second.handlesWrite)
        second.discardIfOrphaned(consentActive = false)
        assertFalse(second.handlesWrite)
        assertTrue(rig.journal.batches.isEmpty())
    }
}
