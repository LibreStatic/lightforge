package com.librestatic.lightforge.core.ml

import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.MediaQrCodeEntity
import com.librestatic.lightforge.core.database.MediaQrRunEntity
import com.librestatic.lightforge.core.model.MediaKey
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrMlEngineTest {
    private fun media(id: Long, generation: Long = 1) = MediaItemEntity(
        volumeName = "external_primary", mediaStoreId = id, mediaType = 1, mimeType = "image/png", displayName = "a.png",
        sizeBytes = 100, width = 100, height = 100, durationMillis = 0, orientationDegrees = 0, dateTakenMillis = null,
        dateAddedSeconds = 1, dateModifiedSeconds = 1, timelineSortMillis = id, generationAdded = 1,
        generationModified = generation, bucketId = 1, bucketDisplayName = "Pictures", relativePath = "Pictures/",
        isFavorite = false, isTrashed = false, isAccessible = true, lastSeenScanId = 1,
    )

    private class FakeStore(private val items: List<MediaItemEntity>) : QrIndexStore {
        val runs = mutableMapOf<Long, MediaQrRunEntity>()
        val codes = mutableMapOf<Long, List<MediaQrCodeEntity>>()
        var rejectWrite = false
        var purged = false
        override suspend fun pending(modelVersion: String, limit: Int) =
            items.filter { it.mediaStoreId !in runs }.take(limit)
        override suspend fun replace(run: MediaQrRunEntity, codes: List<MediaQrCodeEntity>): Boolean {
            if (rejectWrite) return false
            runs[run.mediaStoreId] = run
            this.codes[run.mediaStoreId] = codes
            return true
        }
        override suspend fun purge() { purged = true }
    }

    private fun engine(store: QrIndexStore, permission: () -> Boolean = { true }, scan: (MediaItemEntity) -> List<RawQrCode>) =
        QrMlEngine(store, { scan(it) }, permission, nowMillis = { 42L })

    private val url = RawQrCode(" https://example.com/menu ", "QR_CODE", 0.1f, 0.2f, 0.3f, 0.4f)

    @Test
    fun codesAreParsedAndStoredWithTheirRun() = runBlocking {
        val store = FakeStore(listOf(media(1, generation = 9)))
        val outcome = engine(store) { listOf(url, RawQrCode("hello", "AZTEC", 0.5f, 0.5f, 0.9f, 0.9f)) }.process(null, 10)
        assertEquals(MlChunkOutcome.Complete(1), outcome)
        val stored = store.codes.getValue(1)
        assertEquals(listOf("url", "text"), stored.map { it.type })
        assertEquals(listOf(0, 1), stored.map { it.codeIndex })
        assertEquals("https://example.com/menu", stored[0].content)
        assertEquals("AZTEC", stored[1].format)
        assertEquals(0.4f, stored[0].bottom, 0f)
        assertEquals(MediaQrRunEntity("external_primary", 1, 9, QrMlEngine.ModelVersion, 42L), store.runs.getValue(1))
    }

    @Test
    fun emptyResultStillWritesTheRunSoItIsNotRetried() = runBlocking {
        val store = FakeStore(listOf(media(1)))
        val engine = engine(store) { emptyList() }
        assertEquals(MlChunkOutcome.Complete(1), engine.process(null, 10))
        assertTrue(store.codes.getValue(1).isEmpty())
        assertEquals(MlChunkOutcome.Complete(0), engine.process(null, 10))
    }

    @Test
    fun fullChunkReportsMoreFromTheLastCandidate() = runBlocking {
        val store = FakeStore(listOf(media(1), media(2), media(3)))
        val outcome = engine(store) { emptyList() }.process(null, 2)
        assertEquals(MlChunkOutcome.More(MediaKey("external_primary", 2), 2), outcome)
    }

    @Test
    fun lostPermissionStopsBeforeScanning() = runBlocking {
        val store = FakeStore(listOf(media(1)))
        var scanned = false
        val outcome = engine(store, permission = { false }) { scanned = true; emptyList() }.process(null, 10)
        assertEquals(MlChunkOutcome.PermissionLost, outcome)
        assertTrue(!scanned && store.runs.isEmpty())
    }

    @Test
    fun securityExceptionIsPermissionLostWithoutARun() = runBlocking {
        val store = FakeStore(listOf(media(1)))
        val outcome = engine(store) { throw SecurityException("revoked") }.process(null, 10)
        assertEquals(MlChunkOutcome.PermissionLost, outcome)
        assertTrue(store.runs.isEmpty())
    }

    @Test
    fun missingThumbnailPreservesThePhotoAndContinues() = runBlocking {
        val store = FakeStore(listOf(media(1), media(2)))
        val outcome = engine(store) { if (it.mediaStoreId == 1L) throw FileNotFoundException() else listOf(url) }.process(null, 10)
        assertEquals(MlChunkOutcome.Complete(2), outcome)
        assertTrue(store.codes.getValue(1L).isEmpty())
        assertEquals(setOf(1L, 2L), store.runs.keys)
        assertEquals(1, store.codes.getValue(2L).size)
    }

    @Test
    fun rejectedLastWriteKeepsTheRequestAlive() = runBlocking {
        val store = FakeStore(listOf(media(1))).apply { rejectWrite = true }
        val engine = engine(store) { listOf(url) }
        assertTrue(engine.process(null, 10) is MlChunkOutcome.Retry)
        store.rejectWrite = false
        assertEquals(MlChunkOutcome.Complete(1), engine.process(null, 10))
    }

    @Test
    fun purgeClearsTheStore() = runBlocking {
        val store = FakeStore(emptyList())
        engine(store) { emptyList() }.purgeDerivedData()
        assertTrue(store.purged)
    }

    @Test
    fun taskAndVersionAreStable() {
        val engine = engine(FakeStore(emptyList())) { emptyList() }
        assertEquals(MlTaskType.QrCodes, engine.task)
        assertEquals("mlkit-barcode-scanning-17.3.0", engine.modelVersion)
    }
}
