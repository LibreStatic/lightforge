package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaAction
import com.librestatic.lightforge.core.mediastore.MediaActionPhase
import com.librestatic.lightforge.core.mediastore.MediaActionProgress
import com.librestatic.lightforge.core.mediastore.MediaActionSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemActionGateTest {
    private fun snapshot(phase: MediaActionPhase) = MediaActionSnapshot(
        progress = MediaActionProgress(MediaAction.Write, totalSelected = 2, completed = 2),
        phase = phase,
        nextRequestId = 2,
    )

    @Test fun noSystemActionDoesNotBlock() = assertFalse(systemActionBlocksNewWrite(null))

    /** The finished date/location edit leaves its Complete state behind; it must not stop a rename. */
    @Test fun completedActionDoesNotBlock() =
        assertFalse(systemActionBlocksNewWrite(snapshot(MediaActionPhase.Complete)))

    @Test fun requestInFlightOnlyWhileAwaitingSystem() {
        assertFalse(systemRequestInFlight(null))
        assertFalse(systemRequestInFlight(snapshot(MediaActionPhase.Complete)))
        assertFalse(systemRequestInFlight(snapshot(MediaActionPhase.ReadyForChunk)))
        assertFalse(systemRequestInFlight(snapshot(MediaActionPhase.Cancelled(1, emptyList()))))
        assertTrue(systemRequestInFlight(snapshot(MediaActionPhase.AwaitingSystem(1, emptyList()))))
    }

    @Test fun actionStillWaitingBlocks() {
        assertTrue(systemActionBlocksNewWrite(snapshot(MediaActionPhase.ReadyForChunk)))
        assertTrue(systemActionBlocksNewWrite(snapshot(MediaActionPhase.AwaitingSystem(1, emptyList()))))
        assertTrue(systemActionBlocksNewWrite(snapshot(MediaActionPhase.Cancelled(1, emptyList()))))
    }
}
