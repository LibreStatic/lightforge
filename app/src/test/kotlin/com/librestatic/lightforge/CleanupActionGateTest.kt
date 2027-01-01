package com.librestatic.lightforge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupActionGateTest {
    @Test fun choiceDuringStagingCannotReplaceTheProtectedCopyUntilCompletion() = runBlocking {
        var pending = false
        val gate = CleanupActionGate { pending }
        val counted = CompletableDeferred<Unit>()
        val stage = async(start = CoroutineStart.UNDISPATCHED) {
            gate.runIfIdle {
                counted.await()
                pending = true
                true
            }
        }
        val choice = async(start = CoroutineStart.UNDISPATCHED) {
            gate.runIfIdle { error("A pending request must protect the confirmed choice") }
        }
        assertFalse(choice.isCompleted)
        counted.complete(Unit)
        assertTrue(stage.await().getOrThrow())
        assertFalse(choice.await().getOrThrow())
        pending = false
        assertTrue(gate.runIfIdle { true }.getOrThrow())
    }

    @Test fun failedWriteLeavesPreviousChoiceAndAllowsRetry() = runBlocking {
        val gate = CleanupActionGate { false }
        var saved = 1
        val failure = java.io.IOException("Storage full")
        suspend fun chooseCopy(write: suspend () -> Unit) = gate.runIfIdle {
            write()
            saved = 2
            true
        }
        assertTrue(chooseCopy { throw failure }.exceptionOrNull() === failure)
        org.junit.Assert.assertEquals(1, saved)
        assertTrue(chooseCopy {}.getOrThrow())
        org.junit.Assert.assertEquals(2, saved)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotReportedAsAWriteFailure() {
        runBlocking {
            CleanupActionGate { false }.runIfIdle {
                throw CancellationException()
            }
        }
    }
}
