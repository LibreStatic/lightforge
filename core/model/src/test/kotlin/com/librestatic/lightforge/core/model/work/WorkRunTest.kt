package com.librestatic.lightforge.core.model.work

import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkRunTest {
    @get:Rule val folder = TemporaryFolder()
    private fun run() = WorkRun(folder.root)

    @Test fun beingKilledNeverEndsTheJobEvenWithoutProgress() {
        repeat(25) { launch ->
            run().begin(pid = 100 + launch, nowMillis = 1L)
            assertEquals(WorkVerdict.GoOn, run().judge(ProcessEnd.Ordinary, progress = 0))
        }
        assertNull(run().stopped)
    }

    @Test fun twoCrashesAtTheSamePointStopTheJobAndKeepItForThePerson() {
        run().begin(1, 1L)
        assertEquals(WorkVerdict.GoOn, run().judge(ProcessEnd.Crashed, progress = 7))
        run().begin(2, 2L)
        assertEquals(WorkVerdict.Stop(WorkFailure.KeepsCrashing), run().judge(ProcessEnd.Crashed, progress = 7))
        // It stays stopped at every later launch, without running.
        assertEquals(WorkVerdict.Stop(WorkFailure.KeepsCrashing), run().judge(ProcessEnd.Ordinary, progress = 7))
        run().retry()
        assertNull(run().stopped)
        run().begin(3, 3L)
        assertEquals(WorkVerdict.GoOn, run().judge(ProcessEnd.Crashed, progress = 7))
    }

    @Test fun crashesWithProgressInBetweenAreNotTheJobsFault() {
        repeat(6) { round ->
            run().begin(round, 1L)
            assertEquals(WorkVerdict.GoOn, run().judge(ProcessEnd.Crashed, progress = round.toLong()))
        }
    }

    @Test fun aCrashAfterTheJobEndedIsNotBlamedOnIt() {
        run().begin(1, 1L); run().end()
        assertEquals(WorkVerdict.GoOn, run().judge(ProcessEnd.Crashed, 0))
        run().begin(2, 1L); run().end()
        assertEquals(WorkVerdict.GoOn, run().judge(ProcessEnd.Crashed, 0))
    }

    @Test fun runningOutOfMemoryInFrontOfThePersonSaysSo() {
        run().begin(1, 1L); run().judge(ProcessEnd.OutOfMemory, 3)
        run().begin(2, 1L)
        assertEquals(WorkVerdict.Stop(WorkFailure.NoMemory), run().judge(ProcessEnd.OutOfMemory, 3))
    }

    @Test fun reasonsAreFoundBehindWrappers() {
        assertEquals(WorkFailure.NoSpace, workFailureOf(IllegalStateException(IOException("write failed: ENOSPC (No space left on device)"))))
        assertEquals(WorkFailure.NoSpace, workFailureOf(FileNotFoundException("open failed: ENOSPC")))
        assertEquals(WorkFailure.NoSpace, workFailureOf(NotEnoughSpaceException(5)))
        assertEquals(WorkFailure.NoMemory, workFailureOf(RuntimeException(OutOfMemoryError())))
        assertEquals(WorkFailure.SourceMissing, workFailureOf(FileNotFoundException("No item at content://media/1")))
        assertEquals(WorkFailure.NoAccess, workFailureOf(SecurityException("no")))
        assertEquals(WorkFailure.SourceDamaged, workFailureOf(RuntimeException(WorkFailedException(WorkFailure.SourceDamaged, "x"))))
        assertEquals(WorkFailure.Unknown, workFailureOf(IllegalStateException("?")))
    }
}
