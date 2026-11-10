package com.librestatic.lightforge.feature.importer

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPickerModelTest {
    private fun item(name: String, mime: String = "image/jpeg", date: Long = 1_000_000L, handle: String = name) =
        SourceItem(name, 100, date, mime, handle)

    private val raw = "image/x-sony-arw"

    @Test
    fun rawAndJpegWithSameBasenameCollapse() {
        val tiles = buildTiles("s", listOf(item("A1.ARW", raw), item("A1.JPG"), item("B2.JPG")), ImportLedger())
        assertEquals(2, tiles.size)
        val pair = tiles.first()
        assertTrue(pair.isRawPair)
        assertEquals("A1.JPG", pair.primary.name)
        assertEquals(2, pair.items.size)
    }

    @Test
    fun lonelyRawAndVideoWithSameNameStaySeparate() {
        val tiles = buildTiles("s", listOf(item("A1.ARW", raw), item("A1.MP4", "video/mp4"), item("C.CR2", "image/x-canon-cr2")), ImportLedger())
        assertEquals(3, tiles.size)
        assertFalse(tiles.any { it.isRawPair })
    }

    @Test
    fun twoRawsSharingABasenameAreNotPaired() {
        val tiles = buildTiles("s", listOf(item("A.ARW", raw), item("A.DNG", "image/x-adobe-dng"), item("A.JPG")), ImportLedger())
        assertEquals(3, tiles.size)
    }

    @Test
    fun pairIsImportedOnlyWhenEveryMemberIs() {
        val items = listOf(item("A.ARW", raw), item("A.JPG"))
        val half = ImportLedger().markImported("s", items[1])
        assertFalse(buildTiles("s", items, half).single().alreadyImported)
        val all = half.markImported("s", items[0])
        assertTrue(buildTiles("s", items, all).single().alreadyImported)
    }

    @Test
    fun importedTilesAreNeitherPreselectedNorToggleable() {
        val items = listOf(item("A.JPG"), item("B.JPG"))
        val tiles = buildTiles("s", items, ImportLedger().markImported("s", items[0]))
        val selected = preselectedKeys(tiles)
        assertEquals(setOf("B.JPG"), selected)
        assertEquals(selected, toggleSelection(tiles, selected, "A.JPG"))
        assertEquals(emptySet<String>(), toggleSelection(tiles, selected, "B.JPG"))
        assertEquals(selected, toggleSelection(tiles, selected, "unknown"))
    }

    @Test
    fun selectedItemsExpandsPairsInTileOrder() {
        val tiles = buildTiles("s", listOf(item("A.ARW", raw), item("A.JPG"), item("B.JPG")), ImportLedger())
        assertEquals(listOf("A.ARW", "A.JPG"), selectedItems(tiles, setOf("A.JPG")).map { it.name })
        assertEquals(3, selectedItems(tiles, preselectedKeys(tiles)).size)
    }

    @Test
    fun groupingKeepsTilesUnderTheirPrimaryDate() {
        val day = 86_400_000L
        val tiles = buildTiles("s", listOf(item("A.JPG", date = day * 10), item("B.JPG", date = day * 20)), ImportLedger())
        val groups = groupTilesByDate(tiles, ZoneOffset.UTC)
        assertEquals(listOf("B.JPG", "A.JPG"), groups.map { it.second.single().primary.name })
    }

    @Test
    fun destinationIsSanitizedAndFallsBack() {
        assertEquals("Imported/Pixel 8", sanitizeDestination("  ", "Pixel 8"))
        assertEquals("Imported/Pixel 8", sanitizeDestination("../..", "Pixel 8"))
        assertEquals("Trips/Rome", sanitizeDestination("Trips//Rome/", "x"))
        assertEquals("a/b/c", sanitizeDestination("a/b/c/d", "x"))
        assertEquals("A B", sanitizeDestination("A:B", "x").replace("  ", " "))
    }

    @Test
    fun importTapNeedsSelectionAndConfirmsDeletion() {
        val keep = ImportOptions.default("X")
        assertEquals(ImportTapOutcome.Nothing, importTapOutcome(0, keep))
        assertEquals(ImportTapOutcome.Start, importTapOutcome(3, keep))
        assertEquals(ImportTapOutcome.ConfirmDelete, importTapOutcome(3, keep.copy(deleteAfterImport = true)))
        assertEquals(ImportTapOutcome.Nothing, importTapOutcome(0, keep.copy(deleteAfterImport = true)))
        assertFalse(keep.deleteAfterImport)
    }
}
