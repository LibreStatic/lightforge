package com.librestatic.lightforge.core.mediastore

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stands for the end of the process: nothing after it runs, no catch and no clean-up of the code under test. */
private class Killed : Error()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ResumableMediaPublisherTest {
    @get:Rule val folder = TemporaryFolder()
    private val library = FakeRows()
    private val bytes = ByteArray(1_000_000) { (it * 31).toByte() }
    private lateinit var source: File
    private val spec = MediaWriteSpec("external_primary", MediaKind.Image, "edited-1.png", "image/png", "Pictures/Lightforge")

    @Before fun prepare() {
        source = folder.newFile("result.png").apply { writeBytes(bytes) }
    }

    private fun work() = PartialWork.open(File(folder.root, "job"), "s")
    private fun publisher() = ResumableMediaPublisher(library, work(), Dispatchers.Unconfined)

    /** Runs until it is through, a new process each time, and returns how many runs it took. */
    private fun runToEnd(): Int {
        repeat(20) { run ->
            try {
                runBlocking { publisher().publish(source, spec) }
                return run + 1
            } catch (_: Killed) {
                library.killAt = null
            }
        }
        error("never finished")
    }

    private fun assertOneCompleteItem() {
        assertEquals(1, library.rows.size)
        val row = library.rows.values.single()
        assertFalse(row.pending)
        assertArrayEquals(bytes, row.file.readBytes())
    }

    @Test fun beingKilledAtAnyPointLeavesExactlyOneItem() {
        FakeRows.Point.entries.forEach { point ->
            library.reset()
            File(folder.root, "job").deleteRecursively()
            library.killAt = point
            assertEquals("$point", 2, runToEnd())
            assertOneCompleteItem()
            // The note of the job itself may also be lost after that; asking again must not add a second item.
            runBlocking { publisher().publish(source, spec) }
            assertOneCompleteItem()
        }
    }

    @Test fun copyingGoesOnFromWhereItWas() {
        library.killAt = FakeRows.Point.HalfWritten
        runToEnd()
        assertOneCompleteItem()
        assertEquals(bytes.size.toLong(), library.written)
    }

    @Test fun aDamagedFirstHalfIsWrittenAgain() {
        library.killAt = FakeRows.Point.HalfWritten
        runCatching { runBlocking { publisher().publish(source, spec) } }.exceptionOrNull().let { assertTrue(it is Killed) }
        library.killAt = null
        library.rows.values.single().file.let { file -> RandomAccessFile(file, "rw").use { it.write(byteArrayOf(9, 9, 9)) } }
        runBlocking { publisher().publish(source, spec) }
        assertOneCompleteItem()
    }

    @Test fun nothingIsVisibleBeforeItIsComplete() {
        library.killAt = FakeRows.Point.HalfWritten
        runCatching { runBlocking { publisher().publish(source, spec) } }
        assertTrue(library.rows.values.single().pending)
    }

    @Test fun anInterruptionKeepsTheRowAndDiscardingRemovesIt() {
        runCatching { runBlocking { publisher().publish(source, spec, beforePublish = { throw CancellationException("closed") }) } }
        assertEquals(1, library.rows.size)
        runBlocking { publisher().discard(spec) }
        assertTrue(library.rows.isEmpty())
        assertNull(work().value("publication"))
    }

    @Test fun discardingNeverTouchesAPublishedItem() {
        runBlocking { publisher().publish(source, spec); publisher().discard(spec) }
        assertOneCompleteItem()
    }
}

private class FakeRows : PublicationRows {
    enum class Point { Inserted, HalfWritten, Written, BeforePublishing, Published }
    class Row(val file: File, val spec: MediaWriteSpec, var pending: Boolean = true)

    val rows = LinkedHashMap<String, Row>()
    var killAt: Point? = null
    var written = 0L

    fun reset() { rows.clear(); written = 0L; killAt = null }
    private fun point(at: Point) { if (killAt == at) throw Killed() }

    override fun insertPending(spec: MediaWriteSpec): String {
        val key = "content://media/external_primary/images/media/${rows.size + 1}"
        rows[key] = Row(File.createTempFile("row", null).apply { deleteOnExit() }, spec)
        point(Point.Inserted)
        return key
    }

    override fun findOwn(spec: MediaWriteSpec) =
        rows.entries.firstOrNull { it.value.spec.displayName == spec.displayName && it.value.spec.relativePath == spec.relativePath }?.key

    override fun state(row: String) = when (rows[row]?.pending) {
        null -> PublicationRows.State.Missing
        true -> PublicationRows.State.Pending
        false -> PublicationRows.State.Published
    }

    override fun size(row: String) = rows.getValue(row).file.length()

    override suspend fun writeFrom(row: String, offset: Long, write: suspend (FileOutputStream) -> Unit) {
        val file = rows.getValue(row).file
        RandomAccessFile(file, "rw").use { it.setLength(offset) }
        val target = object : FileOutputStream(file, true) {
            override fun write(buffer: ByteArray, from: Int, count: Int) {
                super.write(buffer, from, count)
                written += count
                if (file.length() >= 500_000) point(Point.HalfWritten)
            }
        }
        target.use { write(it) }
        point(Point.Written)
    }

    override fun read(row: String): InputStream = rows.getValue(row).file.inputStream()
    override fun setFileDate(row: String, millis: Long) = Unit
    override fun publish(row: String): Boolean {
        point(Point.BeforePublishing)
        rows.getValue(row).pending = false
        point(Point.Published)
        return true
    }
    override fun delete(row: String) { rows.remove(row) }
}
