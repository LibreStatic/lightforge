package com.librestatic.lightforge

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
        assertTrue(stage.await())
        assertFalse(choice.await())
        pending = false
        assertTrue(gate.runIfIdle { true })
    }
}
