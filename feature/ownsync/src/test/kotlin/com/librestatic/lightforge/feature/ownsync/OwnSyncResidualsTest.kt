package com.librestatic.lightforge.feature.ownsync

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnSyncResidualsTest {
    private val name = "Lightforge-Sync-x/a/.lightforge-sync-r-1.partial"

    /** As the runner does it: the name is written down, then the upload is tried. */
    private fun stopped(present: () -> Boolean): OwnSyncRun {
        var run = OwnSyncRun("run", "job", residuals = listOf(name))
        assertThrows(IOException::class.java) {
            uploading(present, { run = run.settle(name, it) }) { throw IOException("NO_SPACE") }
        }
        return run
    }

    @Test
    fun aStopBeforeTheFileWasMadeLeavesNothingListed() {
        assertEquals(emptyList<String>(), stopped { false }.residuals)
    }

    @Test
    fun aFileThatIsThereIsSaidToBeThere() {
        val run = stopped { true }
        assertEquals(listOf(name), run.residuals)
        assertEquals(listOf(name), run.found)
    }

    @Test
    fun aFileThatCouldNotBeCheckedStaysListedAndIsNotSaidToBeThere() {
        val run = stopped { throw IOException("gone") }
        assertEquals(listOf(name), run.residuals)
        assertEquals(emptyList<String>(), run.found)
    }

    @Test
    fun onlyNamesTheAppMakesAreLookedForAgain() {
        assertTrue(ownTemporary(name))
        assertTrue(ownTemporary(".lightforge-sftp-probe-1.part"))
        assertFalse(ownTemporary("someone.jpg"))
        assertFalse(ownTemporary("a/notes.partial"))
    }
}
