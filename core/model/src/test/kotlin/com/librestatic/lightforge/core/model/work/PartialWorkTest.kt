package com.librestatic.lightforge.core.model.work

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PartialWorkTest {
    @get:Rule val folder = TemporaryFolder()
    private val directory get() = File(folder.root, "job")
    private fun open(signature: String = "photo+recipe+v1") = PartialWork.open(directory, signature)

    @Test fun aFinishedPartIsNotMadeAgainAfterAKill() {
        var made = 0
        repeat(5) {
            // Each round is a new process: nothing in memory survives.
            open().part("rendered") { file -> made++; file.writeText("pixels") }
        }
        assertEquals(1, made)
        assertEquals("pixels", open().finished("rendered")!!.readText())
    }

    @Test fun aPartThatWasBeingWrittenIsNotUsed() {
        val killed = open()
        killed.draft("rendered").writeText("half")
        assertNull(open().finished("rendered"))
        open().part("rendered") { file -> assertFalse(file.exists()); file.writeText("whole") }
        assertEquals("whole", open().finished("rendered")!!.readText())
    }

    @Test fun aPartWithoutItsNoteIsNotUsed() {
        // Killed between the rename and the note.
        open()
        File(directory, "rendered").writeText("whole, but nobody vouches for it")
        assertNull(open().finished("rendered"))
    }

    @Test fun partsOfAnotherSourceRecipeOrVersionAreDiscarded() {
        open().part("rendered") { it.writeText("old") }
        open().record("mime", "image/png")
        val other = open("photo+other recipe+v1")
        assertNull(other.finished("rendered"))
        assertNull(other.value("mime"))
        assertEquals(0L, other.progress)
        assertFalse(File(directory, "rendered").exists())
    }

    @Test fun aDamagedPartIsMadeAgain() {
        val file = open().part("rendered") { it.writeText("pixels") }
        file.writeText("pixelz")
        assertNull(open().finished("rendered"))
        file.delete()
        open().part("rendered") { it.writeText("again") }
        File(directory, "rendered").delete()
        assertNull(open().finished("rendered"))
    }

    @Test fun aGrowingPartGoesOnFromItsLastCommit() {
        open().growing("image").use { part ->
            part.output.write("one,".toByteArray()); part.commit("a")
            part.output.write("two,".toByteArray()); part.commit("b")
            part.output.write("thr".toByteArray()) // Killed here.
        }
        val work = open()
        work.growing("image").use { part ->
            assertEquals(2, part.steps)
            assertEquals("b", part.note)
            part.output.write("three".toByteArray()); part.commit("c")
            part.finish()
        }
        assertEquals("one,two,three", open().finished("image")!!.readText())
        assertEquals(4L, open().progress)
    }

    @Test fun aGrowingPartWhoseBytesChangedStartsOver() {
        open().growing("image").use { it.output.write("one,".toByteArray()); it.commit("a") }
        File(directory, "image${PartialWork.DraftSuffix}").writeText("0ne,")
        open().growing("image").use { part ->
            assertEquals(0, part.steps)
            assertNull(part.note)
            part.output.write(byteArrayOf(7)); part.commit("z")
            assertArrayEquals(byteArrayOf(7), part.finish().readBytes())
        }
    }

    @Test fun aTornManifestMeansStartingOverAndNotReadingGarbage() {
        open().part("rendered") { it.writeText("pixels") }
        val manifest = File(directory, "parts")
        manifest.writeBytes(manifest.readBytes().copyOf(20))
        assertNull(open().finished("rendered"))
    }

    @Test fun notesKeepAnyText() {
        open().record("k=1%", "a=b%0A\nc")
        assertEquals("a=b%0A\nc", open().value("k=1%"))
        open().record("k=1%", null)
        assertNull(open().value("k=1%"))
    }

    @Test fun clearLeavesNothing() {
        val work = open()
        work.part("rendered") { it.writeText("pixels") }
        work.growing("image").use { it.output.write(1); it.commit("") }
        work.clear()
        assertFalse(directory.exists())
        assertNotNull(folder.root.list()); assertTrue(folder.root.list()!!.isEmpty())
    }
}
