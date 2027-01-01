package com.librestatic.lightforge

import com.librestatic.lightforge.core.editing.video.VideoExportPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExportQueueTest {
    @Test
    fun beingInterruptedKeepsWhatWasReached() {
        val interrupted = job(VideoExportJobStatus.Running).copy(
            phase = VideoExportPhase.Publishing,
            progressPermille = 930,
            error = "stale",
        ).afterWorkerInterruption()

        assertEquals(VideoExportJobStatus.Queued, interrupted.status)
        assertEquals(VideoExportPhase.Publishing, interrupted.phase)
        assertEquals(930, interrupted.progressPermille)
        assertNull(interrupted.error)
    }

    @Test
    fun anotherTryStartsWithoutTheOldFailure() {
        val again = job(VideoExportJobStatus.Failed).copy(progressPermille = 700, error = "No space").queuedAgain("work-2")

        assertEquals(VideoExportJobStatus.Queued, again.status)
        assertEquals("work-2", again.workId)
        assertEquals(0, again.progressPermille)
        assertNull(again.error)
        // The same name is what keeps a second file from being added.
        assertEquals("output.mp4", again.displayName)
    }

    @Test
    fun onlyUnfinishedExportsThatNothingRunsAreQueuedAgainOldestFirst() {
        fun of(id: String, status: VideoExportJobStatus, created: Long) =
            job(status).copy(id = id, workId = "work-$id", createdAtMillis = created)
        val jobs = listOf(
            of("late", VideoExportJobStatus.Running, 9), of("early", VideoExportJobStatus.Queued, 2),
            of("alive", VideoExportJobStatus.Running, 3), of("done", VideoExportJobStatus.Completed, 1),
            of("failed", VideoExportJobStatus.Failed, 1), of("cancelled", VideoExportJobStatus.Cancelled, 1),
        )

        val again = videoExportsToQueueAgain(jobs, nowMillis = 100_000) { id ->
            if (id == "work-alive") QueuedVideoExport(running = true, startsAtMillis = Long.MAX_VALUE) else null
        }
        assertEquals(listOf("early", "late"), again.map { it.id })
    }

    @Test
    fun exportsTheSystemMeansToRunMuchLaterStartNowInTheSameOrder() {
        fun of(id: String, created: Long) = job(VideoExportJobStatus.Queued).copy(id = id, workId = id, createdAtMillis = created)
        val jobs = listOf(of("second", 2), of("first", 1))
        fun again(first: QueuedVideoExport) = videoExportsToQueueAgain(jobs, nowMillis = 100_000) { id ->
            // The second one is behind the first: it has no time of its own.
            if (id == "first") first else QueuedVideoExport(running = false, startsAtMillis = Long.MAX_VALUE)
        }.map { it.id }

        assertEquals(listOf("first", "second"), again(QueuedVideoExport(running = false, startsAtMillis = 285_000)))
        assertEquals(emptyList<String>(), again(QueuedVideoExport(running = false, startsAtMillis = 99_000)))
        assertEquals(emptyList<String>(), again(QueuedVideoExport(running = true, startsAtMillis = 285_000)))
    }

    @Test
    fun explicitUserCancellationStaysCancelled() {
        val cancelled = job(VideoExportJobStatus.Cancelled).copy(
            phase = VideoExportPhase.Rendering,
            progressPermille = 420,
            error = "stale",
        ).afterWorkerInterruption()

        assertEquals(VideoExportJobStatus.Cancelled, cancelled.status)
        assertEquals(VideoExportPhase.Rendering, cancelled.phase)
        assertEquals(420, cancelled.progressPermille)
        assertNull(cancelled.error)
    }

    @Test
    fun globalQueueContainsOnlyActiveJobsInFifoOrder() {
        val newestQueued = job(VideoExportJobStatus.Queued).copy(id = "new", createdAtMillis = 30L)
        val running = job(VideoExportJobStatus.Running).copy(
            id = "running",
            createdAtMillis = 10L,
            progressPermille = 425,
        )
        val oldestQueued = job(VideoExportJobStatus.Queued).copy(id = "old", createdAtMillis = 5L)
        val completed = job(VideoExportJobStatus.Completed).copy(id = "done", createdAtMillis = 1L)

        val queue = activeVideoExportQueue(listOf(newestQueued, completed, running, oldestQueued))

        assertEquals(listOf("old", "running", "new"), queue.map(VideoExportJob::id))
        assertEquals(0.425f, requireNotNull(activeVideoExportProgress(queue)), 0.0001f)
        assertTrue(queue.none { it.status == VideoExportJobStatus.Completed })
    }

    private fun job(status: VideoExportJobStatus) = VideoExportJob(
        id = "job",
        workId = "work",
        inputUri = "content://media/input/1",
        encodedRecipe = "recipe",
        displayName = "output.mp4",
        status = status,
        phase = VideoExportPhase.Preparing,
        progressPermille = 0,
        createdAtMillis = 1L,
        updatedAtMillis = 1L,
    )
}
