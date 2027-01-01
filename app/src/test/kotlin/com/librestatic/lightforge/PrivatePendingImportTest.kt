package com.librestatic.lightforge

import org.junit.Assert.assertEquals
import org.junit.Test

class PrivatePendingImportTest {
    @Test fun theItemWaitsWhileTheAlbumIsBeingSetUp() {
        assertEquals(PrivatePendingImportStep.Wait, privatePendingImportStep(true, unlocked = true, albumReady = false))
        assertEquals(PrivatePendingImportStep.OpenPicker, privatePendingImportStep(true, unlocked = true, albumReady = true))
        assertEquals(PrivatePendingImportStep.Wait, privatePendingImportStep(true, unlocked = false, albumReady = true))
    }

    /** Cancelling the setup leaves the album, and nothing is added later. */
    @Test fun leavingTheAlbumForgetsTheItem() {
        assertEquals(PrivatePendingImportStep.Drop, privatePendingImportStep(false, unlocked = true, albumReady = true))
    }
}
