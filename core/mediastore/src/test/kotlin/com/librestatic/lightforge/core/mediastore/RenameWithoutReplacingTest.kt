package com.librestatic.lightforge.core.mediastore

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class RenameWithoutReplacingTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aNameOfAnotherFileOfTheFolderIsTaken() {
        val taken = { name: String -> name.equals("A_11.jpg", ignoreCase = true) }
        assertEquals(true, asksForTakenName("A_12.jpg", "A_11.jpg", taken))
        assertEquals(true, asksForTakenName("A_12.jpg", "a_11.JPG", taken))
        assertEquals(true, asksForTakenName("A_12.jpg", "A_11", taken))
        assertEquals(false, asksForTakenName("A_12.jpg", "A_13.jpg", taken))
        // Its own name, changed in capitals only, is not in anyone's way.
        assertEquals(false, asksForTakenName("a_11.jpg", "A_11.jpg", taken))
    }

    /** Both renames see the name free unless one waits for the other; a plain rename then writes over the first. */
    @Test fun twoRenamesToOneNameAtOnceKeepBothFiles() {
        val first = folder.newFile("first").apply { writeText("one") }
        val second = folder.newFile("second").apply { writeText("two") }
        val target = File(folder.root, "target")
        val entered = CountDownLatch(1)
        val go = CountDownLatch(1)
        val refused = CopyOnWriteArrayList<Throwable>()
        // What rename(2) does: it replaces whatever has the name.
        val move: (Path, Path) -> Unit = { from, to ->
            entered.countDown()
            go.await(5, TimeUnit.SECONDS)
            check(from.toFile().renameTo(to.toFile()))
        }
        fun rename(from: File) = thread {
            runCatching { renameWithoutReplacing(from.toPath(), target.toPath(), move) }.onFailure { refused += it }
        }

        val one = rename(first)
        check(entered.await(5, TimeUnit.SECONDS))
        val two = rename(second)
        two.join(500)
        go.countDown()
        one.join()
        two.join()

        assertEquals(1, refused.size)
        assertEquals(setOf("one", "two"), folder.root.listFiles()!!.map { it.readText() }.toSet())
    }
}
