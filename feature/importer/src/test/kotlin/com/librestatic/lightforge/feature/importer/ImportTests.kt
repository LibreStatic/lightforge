package com.librestatic.lightforge.feature.importer

import com.librestatic.lightforge.core.mediastore.DestinationSpaceProbe
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun item(name: String, size: Long = 4, date: Long = 1_000, mime: String = "image/jpeg") =
    SourceItem(name, size, date, mime, "h-$name")

private class FakeSource(
    val items: List<SourceItem>,
    val failOpen: Set<String> = emptySet(),
    val failMidRead: Set<String> = emptySet(),
    /** The drive goes away in the middle of this item. */
    val unpluggedDuring: String? = null,
    /** Opening this item (and every later one) fails because the drive is gone. */
    val unpluggedAt: String? = null,
    /** How many more times the system still reports the drive after it is gone. */
    var noticedAfter: Int = 0,
) : ImportSource {
    private var unplugged = false
    override fun isConnected() = !unplugged || noticedAfter-- > 0
    override val id = "dev1"
    override val label = "Pixel/8"
    val deleted = mutableListOf<String>()
    override suspend fun list() = items
    override fun open(item: SourceItem): InputStream {
        if (item.name == unpluggedAt) unplugged = true
        if (unplugged) throw java.io.FileNotFoundException("no root")
        if (item.name in failOpen) throw IOException("gone")
        if (item.name in failMidRead || item.name == unpluggedDuring) {
            return object : InputStream() {
                override fun read(): Int {
                    if (item.name == unpluggedDuring) unplugged = true
                    throw IOException("read failed")
                }
            }
        }
        return ByteArrayInputStream(ByteArray(item.sizeBytes.toInt()) { 1 })
    }
    override fun thumbnail(item: SourceItem, sizePx: Int): ByteArray? = null
    override fun delete(item: SourceItem): Boolean { deleted += item.name; return true }
}

private class FakeSink(val failFor: Set<String> = emptySet(), val shortBy: Long = 0) : ImportSink {
    val stored = mutableListOf<ImportTarget>()
    override suspend fun store(target: ImportTarget, input: InputStream): Long {
        val n = input.readBytes().size.toLong() // source IOException surfaces here
        if (target.item.name in failFor) throw IOException("disk")
        stored += target
        return n - shortBy
    }
}

private class MemStore : ImportLedgerStore {
    var ledger = ImportLedger()
    override fun load() = ledger
    override fun save(ledger: ImportLedger) { this.ledger = ledger }
}

class ImportLedgerTest {
    @Test fun matchesOnSourceNameSizeDate() {
        val a = item("a.jpg")
        val l = ImportLedger().markImported("d", a)
        assertTrue(l.isImported("d", a))
        assertFalse(l.isImported("other", a))
        assertFalse(l.isImported("d", a.copy(sizeBytes = 5)))
        assertFalse(l.isImported("d", a.copy(dateMillis = a.dateMillis + 3_000)))
        assertFalse(l.isImported("d", a.copy(name = "b.jpg")))
    }

    @Test fun roundTripsAndSurvivesCorruption() {
        val l = ImportLedger().markImported("d", item("we\tird name.jpg")).markImported("d", item("b.jpg"))
        assertEquals(l, ImportLedger.parse(l.serialize()))
        assertTrue(ImportLedger.parse("garbage").wasCorrupt)
        assertEquals(0, ImportLedger.parse(null).size)
    }

    @Test fun preselectReturnsOnlyNewMedia() {
        val a = item("a.jpg"); val b = item("b.jpg"); val doc = item("c.txt", mime = "text/plain")
        val l = ImportLedger().markImported("d", a)
        assertEquals(listOf(b), ImportSelection.preselect("d", listOf(a, b, doc), l))
    }

    @Test fun groupsByLocalDateNewestFirst() {
        val zone = ZoneId.of("UTC")
        val day = 86_400_000L
        val items = listOf(item("a", date = day + 5), item("b", date = 3 * day), item("c", date = day + 9))
        val groups = groupByDate(items, zone)
        assertEquals(listOf(3L, 1L), groups.map { it.first.toEpochDay() })
        assertEquals(listOf("c", "a"), groups[1].second.map { it.name })
    }

    @Test fun kindFromMime() {
        assertEquals(SourceKind.Video, item("v", mime = "video/mp4").kind)
        assertNull(item("t", mime = "text/plain").kind)
        assertEquals("image/x-adobe-dng", SourceMime.resolve("IMG.DNG", "application/octet-stream"))
    }

    @Test fun sanitizesLabel() {
        assertEquals("Pixel 8", sanitizeDeviceLabel("Pixel/8"))
        assertFalse(".." in sanitizeDeviceLabel("../../etc"))
        assertFalse('/' in sanitizeDeviceLabel("a/b\\c"))
        assertEquals("Camera", sanitizeDeviceLabel("  "))
        assertEquals("Camera", sanitizeDeviceLabel(null))
        assertEquals("Camera", sanitizeDeviceLabel(".."))
    }
}

class ImportEngineTest {
    private fun engine(src: FakeSource, sink: ImportSink, store: MemStore, probe: DestinationSpaceProbe = DestinationSpaceProbe { null }) =
        ImportEngine(src, sink, store, probe)

    private suspend fun ImportEngine.finish(items: List<SourceItem>, delete: Boolean = false): Pair<List<ImportEvent>, ImportResult> {
        val ev = run(items, delete).toList()
        return ev to (ev.last() as ImportEvent.Finished).result
    }

    @Test fun happyPathPlacesImagesAndVideosAndMarksLedger() = runTest {
        val items = listOf(item("a.jpg"), item("b.mp4", mime = "video/mp4"), item("a.dng", mime = "image/x-adobe-dng"))
        val src = FakeSource(items); val sink = FakeSink(); val store = MemStore()
        val (events, result) = engine(src, sink, store).finish(items)
        assertEquals(ImportResult.Completed(3, emptyList(), 0), result)
        assertEquals(
            listOf("Pictures/Imported/Pixel 8", "Movies/Imported/Pixel 8", "Pictures/Imported/Pixel 8"),
            sink.stored.map { it.relativePath },
        )
        assertEquals(listOf("a.jpg", "b.mp4", "a.dng"), sink.stored.map { it.item.name })
        assertEquals(3, store.ledger.size)
        assertTrue(events.filterIsInstance<ImportEvent.Progress>().any { it.progress.currentName == "b.mp4" })
        assertTrue(src.deleted.isEmpty())
    }

    @Test fun customDestinationReplacesImportedFolderAndIsSanitized() = runTest {
        val items = listOf(item("a.jpg"), item("b.mp4", mime = "video/mp4"))
        val sink = FakeSink()
        val events = engine(FakeSource(items), sink, MemStore()).run(items, false, "Trips/../Italy 2026").toList()
        assertTrue(events.last() is ImportEvent.Finished)
        assertEquals(listOf("Pictures/Trips/Italy 2026", "Movies/Trips/Italy 2026"), sink.stored.map { it.relativePath })
    }

    @Test fun blankDestinationKeepsDefault() {
        assertEquals("Pictures/Imported/Pixel 8", importRelativePath(SourceKind.Image, "Pixel/8", null))
        assertEquals("Movies/Imported/Pixel 8", importRelativePath(SourceKind.Video, "Pixel/8", "  "))
    }

    @Test fun skipsAlreadyImported() = runTest {
        val a = item("a.jpg"); val b = item("b.jpg")
        val store = MemStore().apply { ledger = ImportLedger().markImported("dev1", a) }
        val sink = FakeSink()
        val (_, r) = engine(FakeSource(listOf(a, b)), sink, store).finish(listOf(a, b))
        assertEquals(ImportResult.Completed(1, emptyList(), 0), r)
        assertEquals(listOf("b.jpg"), sink.stored.map { it.item.name })
    }

    @Test fun spaceFailureStopsWithoutLedgerEntry() = runTest {
        val a = item("a.jpg", size = 100)
        val store = MemStore(); val sink = FakeSink()
        val (_, r) = engine(FakeSource(listOf(a)), sink, store) { 10L }.finish(listOf(a))
        assertEquals(ImportResult.NotEnoughSpace(0, "a.jpg", 100, 10, remaining = 1, remainingBytes = 100), r)
        assertEquals(0, store.ledger.size)
        assertTrue(sink.stored.isEmpty())
    }

    @Test fun sourceLostMidwayKeepsFinishedAndSkipsPartial() = runTest {
        val items = listOf(item("a.jpg"), item("b.jpg"), item("c.jpg"))
        val src = FakeSource(items, unpluggedDuring = "b.jpg"); val store = MemStore()
        val (_, r) = engine(src, FakeSink(), store).finish(items, delete = true)
        assertEquals(ImportResult.SourceLost(1, 2), r)
        assertEquals(1, store.ledger.size)
        assertTrue(store.ledger.isImported("dev1", items[0]))
        assertFalse(store.ledger.isImported("dev1", items[1]))
        assertEquals(listOf("a.jpg"), src.deleted)
        // Resume: a fixed source finishes the rest, a.jpg is not copied again.
        val sink = FakeSink()
        val (_, r2) = engine(FakeSource(items), sink, store).finish(items)
        assertEquals(ImportResult.Completed(2, emptyList(), 0), r2)
        assertEquals(listOf("b.jpg", "c.jpg"), sink.stored.map { it.item.name })
    }

    @Test fun aDamagedFileOnAConnectedDriveDoesNotStopTheRest() = runTest {
        val items = listOf(item("a.jpg"), item("b.jpg"), item("c.jpg"))
        val src = FakeSource(items, failMidRead = setOf("b.jpg")); val store = MemStore()
        val (_, r) = engine(src, FakeSink(), store).finish(items, delete = true)
        assertEquals(ImportResult.Completed(2, listOf("b.jpg"), 2), r)
        assertFalse(store.ledger.isImported("dev1", items[1]))
        assertEquals(listOf("a.jpg", "c.jpg"), src.deleted)
    }

    @Test fun aDriveUnpluggedBetweenFilesStopsTheImport() = runTest {
        val items = listOf(item("a.jpg"), item("b.jpg"), item("c.jpg"))
        val store = MemStore()
        val (_, r) = engine(FakeSource(items, unpluggedAt = "b.jpg"), FakeSink(), store).finish(items)
        assertEquals(ImportResult.SourceLost(1, 2), r)
        // Unplugged again right after the next file: the count covers both runs.
        val (_, again) = engine(FakeSource(items, unpluggedAt = "c.jpg"), FakeSink(), store).finish(items)
        assertEquals(ImportResult.SourceLost(2, 1), again)
    }

    @Test fun aLateNoticeOfTheUnpluggedDriveIsStillNotAFinishedImport() = runTest {
        val items = listOf(item("a.jpg"), item("b.jpg"), item("c.jpg"))
        val src = FakeSource(items, unpluggedAt = "b.jpg", noticedAfter = 2)
        val (_, r) = engine(src, FakeSink(), MemStore()).finish(items)
        assertEquals(ImportResult.SourceLost(1, 2), r)
    }

    @Test fun anUnpluggedCameraIsNotAnEmptyOne() = runTest {
        val api = object : MtpApi {
            override fun objects() = emptyList<MtpObject>()
            override fun thumbnail(handle: Int): ByteArray? = null
            override fun importTo(handle: Int, dest: java.io.File) = false
            override fun delete(handle: Int) = false
            override fun isConnected() = false
        }
        val failure = runCatching { MtpImportSource(api, java.io.File("unused"), "cam", "Cam").list() }.exceptionOrNull()
        assertTrue(failure is IOException)
    }

    @Test fun openFailureIsNotSourceLostWhenItIsNotAReadError() = runTest {
        val a = item("a.jpg")
        val (_, r) = engine(FakeSource(listOf(a), failOpen = setOf("a.jpg")), FakeSink(), MemStore()).finish(listOf(a))
        // The device is still there, so a file that does not open is a plain per-item failure.
        assertEquals(ImportResult.Completed(0, listOf("a.jpg"), 0), r)
    }

    @Test fun deleteOnlyAfterSuccessAndOnlyWhenEnabled() = runTest {
        val items = listOf(item("a.jpg"), item("b.jpg"), item("c.jpg"))
        val src = FakeSource(items); val sink = FakeSink(failFor = setOf("b.jpg"))
        val (_, r) = engine(src, sink, MemStore()).finish(items, delete = true)
        assertEquals(ImportResult.Completed(2, listOf("b.jpg"), 2), r)
        assertEquals(listOf("a.jpg", "c.jpg"), src.deleted)

        val src2 = FakeSource(items)
        engine(src2, FakeSink(), MemStore()).finish(items, delete = false)
        assertTrue(src2.deleted.isEmpty())
    }

    @Test fun sizeMismatchIsFailureAndNotDeleted() = runTest {
        val a = item("a.jpg"); val src = FakeSource(listOf(a)); val store = MemStore()
        val (_, r) = engine(src, FakeSink(shortBy = 1), store).finish(listOf(a), delete = true)
        assertEquals(ImportResult.Completed(0, listOf("a.jpg"), 0), r)
        assertEquals(0, store.ledger.size)
        assertTrue(src.deleted.isEmpty())
    }
}
