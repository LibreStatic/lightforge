package com.librestatic.lightforge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServerVideoPositionsTest {
    @get:Rule val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "albums/positions.txt") }
    private val minute = 60_000L

    private fun positions() = ServerVideoPositions(file)

    @Test
    fun aVideoGoesOnWhereItWasLeftAfterTheAppIsClosed() {
        positions().save("a", 30_000, minute, remember = true)

        assertEquals(30_000, positions().restored("a", minute))
        // The length is not known until the server answers.
        assertEquals(30_000, positions().restored("a", 0))
        assertEquals(0, positions().restored("b", minute))
    }

    @Test
    fun oneThatEndedOrThatThePersonDoesNotWantRememberedStartsOver() {
        val positions = positions()
        positions.save("a", 30_000, minute, remember = true)
        positions.save("b", 30_000, minute, remember = true)

        positions.save("a", minute - 1_000, minute, remember = true)
        positions.save("b", 30_000, minute, remember = false)

        assertEquals(0, positions().restored("a", minute))
        assertEquals(0, positions().restored("b", minute))
    }

    @Test
    fun onlyTheLastOnesAreKept() {
        val positions = positions()
        repeat(501) { positions.save("video $it", 30_000, minute, remember = true) }

        assertEquals(0, positions().restored("video 0", minute))
        assertEquals(30_000, positions().restored("video 500", minute))
    }

    @Test
    fun aDamagedFileIsNoProblem() {
        file.parentFile!!.mkdirs()
        file.writeText("[{\n12 a\n")

        assertEquals(0, positions().restored("a", minute))
        positions().save("a", 30_000, minute, remember = true)
        assertEquals(30_000, positions().restored("a", minute))
        assertFalse(File(file.path + ".new").exists())
        assertTrue(file.isFile)
    }
}
