package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.RenameStatus
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which names a batch rename treats as taken: the ones on the device, not the ones the library remembers. */
class BatchRenameNamesTest {
    private val volume = "external_primary"
    private val folder = "Pictures/Trip/"

    private fun reader(disk: List<String>?, library: List<String> = emptyList(), listed: List<ListedFileName>? = emptyList()) = FolderNameReader(
        onDisk = { _, _ -> disk },
        listed = { _, _ -> listed },
        indexed = { _, _ -> library },
        exists = { _, _, name -> disk.orEmpty().any { it.equals(name, ignoreCase = true) } },
    )

    /** Opens the sheet over [library] (id to the name the library has) and plans "Trip_{n:3}". */
    private fun plan(library: Map<Long, String>, device: Map<Long, String>, names: FolderNameReader) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        try {
            val controller = BatchRenameController(
                journal = BatchRenameJournal(File.createTempFile("batch-names", ".txt").also { it.deleteOnExit() }),
                scope = scope,
                resolver = { error("not used while planning") },
                advanced = { null },
                existingNames = names::takenNames,
                loadSources = { keys ->
                    keys.map { BatchRenameSource(it, MediaKind.Image, volume, folder, library.getValue(it.mediaStoreId), it.mediaStoreId, "Trip") }
                },
                applyHint = {},
                currentName = { device[it.key.mediaStoreId] },
            )
            controller.open(library.keys.map { MediaKey(volume, it) })
            withTimeout(10_000) { controller.draft.first { it?.plan?.isNotEmpty() == true } }
            controller.updatePattern("Trip_{n:3}")
            withTimeout(10_000) { controller.draft.first { it?.pattern == "Trip_{n:3}" } }!!.plan.map { it.newName to it.status }
        } finally {
            scope.cancel()
        }
    }

    @Test fun theSamePatternAfterAnUndoGetsNoSuffix() {
        val device = mapOf(1L to "a.jpg", 2L to "b.jpg")
        // The library still has the names of the undone batch, for one item under its row and for another as a leftover.
        val result = plan(
            library = mapOf(1L to "Trip_002.jpg", 2L to "b.jpg"),
            device = device,
            names = reader(disk = device.values.toList(), library = listOf("Trip_001.jpg", "Trip_002.jpg", "b.jpg")),
        )
        assertEquals(listOf("Trip_001.jpg" to RenameStatus.Renamed, "Trip_002.jpg" to RenameStatus.Renamed), result)
    }

    @Test fun aRealFileWithThatNameStillGetsASuffix() {
        val device = mapOf(1L to "a.jpg", 2L to "b.jpg")
        val result = plan(device, device, reader(disk = listOf("a.jpg", "b.jpg", "trip_001.JPG")))
        assertEquals(listOf("Trip_001 (2).jpg" to RenameStatus.RenamedWithSuffix, "Trip_002.jpg" to RenameStatus.Renamed), result)
    }

    @Test fun theItemsBeingRenamedDoNotBlockEachOther() {
        val device = mapOf(1L to "Trip_002.jpg", 2L to "Trip_001.jpg")
        val result = plan(device, device, reader(disk = device.values.toList(), library = device.values.toList()))
        assertEquals(listOf("Trip_001.jpg" to RenameStatus.Renamed, "Trip_002.jpg" to RenameStatus.Renamed), result)
    }

    @Test fun namesOfFilesInTheTrashStayReserved() = runBlocking {
        val taken = reader(disk = listOf(".trashed-1767000000-x.jpg", "a.jpg"), listed = listOf(ListedFileName("y.jpg", setAside = true))).takenNames(volume, folder)
        assertEquals(setOf("x.jpg", "y.jpg", "a.jpg"), taken)
    }

    @Test fun aNameTheSystemStillListsWithoutAFileIsFree() = runBlocking {
        val taken = reader(disk = listOf("a.jpg"), listed = listOf(ListedFileName("old.jpg", setAside = false))).takenNames(volume, folder)
        assertEquals(setOf("a.jpg"), taken)
    }

    @Test fun withoutDiskAccessTheSystemDecidesAndTheLibraryIsTheLastResort() = runBlocking {
        val listed = listOf(ListedFileName("a.jpg", setAside = false))
        assertEquals(setOf("a.jpg"), reader(disk = null, library = listOf("old.jpg"), listed = listed).takenNames(volume, folder))
        assertEquals(setOf("old.jpg"), reader(disk = null, library = listOf("old.jpg"), listed = null).takenNames(volume, folder))
    }
}
