package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.MislabelledRow
import com.librestatic.lightforge.core.database.PendingProbeRow
import com.librestatic.lightforge.core.database.ProbeResultRow
import com.librestatic.lightforge.core.mediastore.MediaFileProbe
import com.librestatic.lightforge.core.mediastore.ProbedDetails
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.MislabelledMedia
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

class PendingMediaProberTest {
    @Test
    fun probesNewestFirstAppliesResultsAndClearsTheFlag() = runTest {
        val store = FakeProbeStore(row(1, sort = 10), row(2, sort = 30), row(3, sort = 20))
        val probe = RecordingProbe { ProbedDetails(900, 640, 480, true) }
        val progress = mutableListOf<Pair<Int, Int>>()

        PendingMediaProber(store, probe, batchSize = 2).run { done, remaining -> progress += done to remaining }

        assertEquals(setOf(2L, 3L), probe.order.take(2).toSet())
        assertEquals(1L, probe.order[2])
        assertEquals(3, store.applied.size)
        assertEquals(ProbeResultRow("external_primary", 2, 1, 900, 640, 480, true), store.applied.first { it.mediaStoreId == 2L })
        assertTrue(store.pending.isEmpty())
        assertEquals(listOf(2 to 1, 3 to 0), progress)
    }

    @Test
    fun aFailedProbeStillClearsTheFlagWithoutInventingValues() = runTest {
        val store = FakeProbeStore(row(1))
        val probe = RecordingProbe { throw java.io.IOException("unparseable") }

        PendingMediaProber(store, probe).run()

        assertEquals(ProbeResultRow("external_primary", 1, 1, 0, 0, 0, false), store.applied.single())
        assertTrue(store.pending.isEmpty())
    }

    @Test
    fun aFileThatIsTheOtherKindThanItsNameSaysIsRetyped() = runTest {
        val store = FakeProbeStore(row(1))
        val probe = RecordingProbe {
            ProbedDetails(0, 640, 480, false, actualKind = MediaKind.Video, actualMimeType = "video/mp4")
        }

        PendingMediaProber(store, probe).run()

        val applied = store.applied.single()
        assertEquals(3, applied.mediaType)
        assertEquals("video/mp4", applied.mimeType)
    }

    /** The index still says what these files are, so a lost record of them is written again without reading them. */
    @Test
    fun aLostRecordOfMislabelledFilesIsWrittenAgainFromTheIndex() = runTest {
        MislabelledMedia.install(java.io.File.createTempFile("mislabelled", "tsv").apply { delete(); deleteOnExit() })
        val store = FakeProbeStore().apply {
            mislabelled += MislabelledRow("external_primary", 41, 1, "image/jpeg", 640, 480, 0, 12, 34)
        }

        PendingMediaProber(store, RecordingProbe { error("no file is read") }).run()

        assertEquals(
            MislabelledMedia.Entry("external_primary", 41, MediaKind.Image, "image/jpeg", 640, 480, 0, 12, 34),
            MislabelledMedia.find("external_primary", 41),
        )
        MislabelledMedia.remove(41)
    }

    @Test
    fun aCaptureDateIsReportedOnlyForRowsWithoutOne() = runTest {
        val store = FakeProbeStore(row(1), row(2).let { (pending, sort) -> pending.copy(dateTakenMillis = 77) to sort })
        PendingMediaProber(store, RecordingProbe { ProbedDetails(0, 1, 1, false, dateTakenMillis = 5_000) }).run()
        assertEquals(mapOf(1L to 5_000L, 2L to 0L), store.applied.associate { it.mediaStoreId to it.dateTakenMillis })
    }

    @Test
    fun filesOfADriveTakenOutMidRunAreReadOnceItIsBack() = runTest {
        val store = FakeProbeStore(row(1, sort = 4), row(2, sort = 3).onUsb(), row(3, sort = 2).onUsb(), row(4, sort = 1))
        var usbConnected = true
        val probe = RecordingProbe { key ->
            if (key == 1L) usbConnected = false
            when {
                usbConnected || key == 1L || key == 4L -> ProbedDetails(5, 1, 1, false)
                key == 2L -> ProbedDetails(0, 0, 0, false, unreadable = true)
                else -> throw IllegalArgumentException("Volume usb not found")
            }
        }
        val prober = PendingMediaProber(
            store, probe, batchSize = 3, parallelism = 1, volumeConnected = { it != "usb" || usbConnected },
        )
        prober.run()
        assertEquals(listOf(1L, 4L), store.applied.map { it.mediaStoreId })
        assertEquals(listOf(2L, 3L), store.pending.map { it.mediaStoreId })

        usbConnected = true
        store.pending.removeAll { it.mediaStoreId == 1L }
        prober.run()
        assertTrue(store.pending.isEmpty())
        assertEquals(5L, store.applied.last().durationMillis)
    }

    @Test
    fun aMissingDateIsReportedOnlyWhenTheFileWasRead() = runTest {
        val store = FakeProbeStore(row(1), row(2))
        PendingMediaProber(store, RecordingProbe { key ->
            ProbedDetails(0, 1, 1, false, unreadable = key == 2L, hasNoCaptureDate = key == 1L)
        }).run()
        assertEquals(mapOf(1L to true, 2L to false), store.applied.associate { it.mediaStoreId to it.hasNoCaptureDate })
    }

    @Test
    fun aRowRewrittenMeanwhileIsNotClobberedAndTheRunDoesNotSpin() = runTest {
        val store = FakeProbeStore(row(1)).apply { rewriteBeforeApply = true }
        PendingMediaProber(store, RecordingProbe { ProbedDetails(1, 1, 1, false) }).run()
        assertEquals(1, store.batches)
        assertEquals(1, store.pending.size)
    }

    @Test
    fun permissionLossKeepsTheFlagAndStopsTheRun() = runTest {
        val store = FakeProbeStore(row(1, sort = 20), row(2, sort = 10))
        val probe = RecordingProbe { key -> if (key == 2L) throw SecurityException("revoked") else ProbedDetails(5, 1, 1, false) }

        PendingMediaProber(store, probe, batchSize = 2).run()

        assertEquals(listOf(1L), store.applied.map { it.mediaStoreId })
        assertEquals(listOf(2L), store.pending.map { it.mediaStoreId })
        assertEquals(1, store.batches)
    }

    @Test
    fun cancellationStopsTheRunBetweenBatches() = runBlocking {
        val store = FakeProbeStore(row(1, sort = 3), row(2, sort = 2), row(3, sort = 1))
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val probe = RecordingProbe { started.countDown(); release.await(); ProbedDetails(1, 1, 1, false) }
        val job = async(Dispatchers.Default, start = CoroutineStart.DEFAULT) {
            PendingMediaProber(store, probe, batchSize = 1, parallelism = 1).run()
        }
        started.await()
        val cancelling = async(Dispatchers.Default) { job.cancelAndJoin() }
        release.countDown()
        cancelling.await()
        assertTrue(store.pending.isNotEmpty())
    }

    @Test
    fun aSecondRunWhileOneIsActiveReturnsImmediately() = runTest {
        val store = FakeProbeStore(row(1))
        val prober = PendingMediaProber(store, RecordingProbe { ProbedDetails(1, 1, 1, false) })
        prober.run()
        prober.run()
        assertEquals(1, store.applied.size)
    }

    private class RecordingProbe(private val body: (Long) -> ProbedDetails) : MediaFileProbe {
        val order = CopyOnWriteArrayList<Long>()
        override fun probe(
            key: com.librestatic.lightforge.core.model.MediaKey,
            kind: com.librestatic.lightforge.core.model.MediaKind,
            mimeType: String?, dateModifiedSeconds: Long, durationMillis: Long, width: Int, height: Int,
            dateTakenMillis: Long?,
        ): ProbedDetails {
            order += key.mediaStoreId
            return body(key.mediaStoreId)
        }
    }

    private class FakeProbeStore(vararg rows: Pair<PendingProbeRow, Long>) : PendingProbeStore {
        val pending = rows.sortedWith(compareByDescending<Pair<PendingProbeRow, Long>> { it.second }
            .thenByDescending { it.first.mediaStoreId }).map { it.first }.toMutableList()
        val applied = mutableListOf<ProbeResultRow>()
        var batches = 0
        var rewriteBeforeApply = false
        val mislabelled = mutableListOf<MislabelledRow>()

        override suspend fun mislabelledRows() = mislabelled.toList()

        override suspend fun pendingProbeRows(limit: Int) = pending.take(limit)
        override suspend fun pendingProbeCount() = pending.size
        override suspend fun applyProbeResults(results: List<ProbeResultRow>): Int {
            batches++
            if (rewriteBeforeApply) return 0 // generation guard: the row was rewritten, nothing matches
            applied += results
            val ids = results.map { it.mediaStoreId }.toSet()
            pending.removeAll { it.mediaStoreId in ids }
            return results.size
        }
    }

    private companion object {
        fun Pair<PendingProbeRow, Long>.onUsb() = first.copy(volumeName = "usb") to second

        fun row(id: Long, sort: Long = id) = PendingProbeRow(
            "external_primary", id, 3, "video/x-flv", 1, 1, 0, 0, 0,
        ) to sort
    }
}
