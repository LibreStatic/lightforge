package com.librestatic.lightforge

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import com.librestatic.lightforge.core.model.work.NotEnoughSpaceException
import com.librestatic.lightforge.core.model.work.ProcessEnd
import com.librestatic.lightforge.core.model.work.WorkFailedException
import com.librestatic.lightforge.core.model.work.WorkFailure
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PendingWorkTest {
    @get:Rule val folder = TemporaryFolder()
    private var pid = 1
    private var free = Long.MAX_VALUE / 2
    private val key = PendingWorkKind.Photo.key(7)

    /** What a new process finds on disk. [end] is how the one before it ended. */
    private fun launchApp(end: ProcessEnd = ProcessEnd.Ordinary, version: Long = 1) =
        PendingWork(File(folder.root, "work"), version, pid = ++pid, processEnd = { _, _ -> end }, freeBytes = { free })

    /** Runs the job until the process "dies" inside it: its notes stay as a kill would leave them. */
    private fun dieDuring(app: PendingWork, during: () -> Unit = {}) {
        val copy = File(folder.root, "at-kill")
        runBlocking {
            app.run(key) {
                during()
                copy.deleteRecursively()
                File(folder.root, "work").copyRecursively(copy)
            }
        }
        File(folder.root, "work").deleteRecursively()
        copy.copyRecursively(File(folder.root, "work"))
    }

    private fun failure(block: suspend () -> Unit): Throwable? = runBlocking { runCatching { block() }.exceptionOrNull() }

    @Test
    fun beingClosedAnyNumberOfTimesNeverDropsAJob() {
        repeat(10) { dieDuring(launchApp()) }
        val app = launchApp()
        assertEquals("done", runBlocking { app.run(key) { "done" } })
        assertTrue(app.stopped.value.isEmpty())
    }

    @Test
    fun crashingTwiceAtTheSamePointStopsTheJobAndRetryStartsClean() {
        dieDuring(launchApp())
        dieDuring(launchApp(ProcessEnd.Crashed))
        val app = launchApp(ProcessEnd.Crashed)
        var ran = false
        val failure = failure { app.run(key) { ran = true } }
        assertFalse(ran)
        assertEquals(WorkFailure.KeepsCrashing, (failure as WorkFailedException).failure)

        app.retry(key)
        dieDuring(app)
        assertNull(failure { launchApp(ProcessEnd.Crashed).run(key) { } })
    }

    @Test
    fun aJobThatAdvancesBetweenCrashesGoesOn() {
        repeat(6) { round ->
            dieDuring(launchApp(ProcessEnd.Crashed)) {
                // In the same process as the run, like the real steps.
                PendingWork(File(folder.root, "work"), 1, 0, { _, _ -> ProcessEnd.Ordinary }, { free })
                    .partial(key, "photo").part("step-$round") { it.writeText("x") }
            }
        }
        assertNull(failure { launchApp(ProcessEnd.Crashed).run(key) { } })
    }

    @Test
    fun aJobThatStoppedKeepsItsReasonAndLosesItsParts() {
        val app = launchApp()
        val part = app.partial(key, "photo").part("step") { it.writeText("x") }
        app.stop(key, PendingWorkKind.Photo, IOException("write", NotEnoughSpaceException(5_000)))
        assertFalse(part.exists())

        val later = launchApp()
        assertEquals(listOf(StoppedWork(key, PendingWorkKind.Photo, WorkFailure.NoSpace, 5_000)), later.stopped.value)
        assertTrue(later.isStopped(key))
        assertTrue(failure { later.run(key) { } } is WorkFailedException)
        later.retry(key)
        assertTrue(later.stopped.value.isEmpty())
        assertTrue(launchApp().stopped.value.isEmpty())
    }

    @Test
    fun theReasonComesFromWhatWentWrong() {
        fun reason(failure: Throwable) = stoppedWork(key, PendingWorkKind.Photo, failure).run { this.failure to message }
        assertEquals(WorkFailure.SourceDamaged to null, reason(WorkFailedException(WorkFailure.SourceDamaged, "bounds")))
        assertEquals(WorkFailure.NoMemory to null, reason(OutOfMemoryError()))
        assertEquals(WorkFailure.NoSpace to null, reason(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(WorkFailure.Unsupported to "Too large", reason(IOException(ExplainedFailure("Too large"))))
        assertEquals(WorkFailure.Unknown to null, reason(IllegalStateException()))
    }

    @Test
    fun missingRoomIsNoticedBeforeAnyWork() {
        free = 40L * 1_024 * 1_024
        val app = launchApp()
        app.ensureSpace(0)
        app.ensureSpace(8L * 1_024 * 1_024)
        try {
            app.ensureSpace(10L * 1_024 * 1_024)
            fail("There was not enough room")
        } catch (failure: NotEnoughSpaceException) {
            assertEquals(2L * 1_024 * 1_024, failure.missingBytes)
        }
    }

    @Test
    fun partsOfAnotherVersionOfTheAppAreNotUsed() {
        launchApp(version = 1).partial(key, "photo").part("step") { it.writeText("x") }
        assertTrue(launchApp(version = 1).partial(key, "photo").finished("step") != null)
        assertNull(launchApp(version = 2).partial(key, "photo").finished("step"))
    }

    @Test
    fun onlyFilesOfJobsThatStillExistStay() {
        val app = launchApp()
        val video = PendingWorkKind.Video.key("a")
        listOf(key, PendingWorkKind.Photo.key(8), video).forEach { app.partial(it, "x").part("step") { file -> file.writeText("x") } }
        app.sweep(setOf(PendingWorkKind.Photo), setOf(key))
        assertEquals(setOf(key, video), File(folder.root, "work").list().orEmpty().toSet())
        app.forget(key)
        app.forget(video)
        assertEquals(0, File(folder.root, "work").list().orEmpty().size)
    }

    @Test
    fun aFinishedJobLeavesNothingBehind() {
        val app = launchApp()
        runBlocking {
            app.run(key) {
                app.partial(key, "photo").part("step") { it.writeText("x") }
                app.forget(key)
            }
        }
        assertEquals(0, File(folder.root, "work").list().orEmpty().size)
    }

    @Test
    fun theSameJobNeverRunsTwiceAtOnceAndIsNotSweptMeanwhile() = runBlocking {
        val app = launchApp()
        val inside = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val order = ArrayList<String>()
        val first = async { app.run(key) { inside.complete(Unit); release.await(); order += "first" } }
        inside.await()
        val second = async { app.run(key) { order += "second" } }
        yield()
        app.sweep(setOf(PendingWorkKind.Photo), emptySet())
        assertTrue(File(folder.root, "work/$key").isDirectory)
        release.complete(Unit)
        first.await(); second.await()
        assertEquals(listOf("first", "second"), order)
    }

    @Test
    fun leavingAJobIsNotAFailure() = runBlocking {
        val app = launchApp()
        repeat(5) {
            val started = CompletableDeferred<Unit>()
            val run = launch { app.run(key) { started.complete(Unit); awaitCancellation() } }
            started.await()
            run.cancelAndJoin()
        }
        assertTrue(app.stopped.value.isEmpty())
        assertEquals(1, app.run(key) { 1 })
    }

    @Test
    fun onlyWhatTheJobCanHaveCausedCountsAgainstIt() {
        val inUse = RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        val cached = RunningAppProcessInfo.IMPORTANCE_CACHED
        listOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR).forEach {
            assertEquals(ProcessEnd.Crashed, classifyProcessEnd(it, cached))
        }
        assertEquals(ProcessEnd.OutOfMemory, classifyProcessEnd(ApplicationExitInfo.REASON_LOW_MEMORY, inUse))
        assertEquals(ProcessEnd.Ordinary, classifyProcessEnd(ApplicationExitInfo.REASON_LOW_MEMORY, cached))
        listOf(
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_SIGNALED,
            ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_UNKNOWN, ApplicationExitInfo.REASON_EXIT_SELF,
        ).forEach { assertEquals(ProcessEnd.Ordinary, classifyProcessEnd(it, inUse)) }
    }
}
