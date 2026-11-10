package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.data.AlbumFolderRules
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumFolderRef
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumFolderLogicTest {
    private fun album(id: Long) = AlbumSummary(AlbumKey.Virtual(id), "A$id", 1, null, null, AlbumAvailability.Available)
    private fun physical(id: Long) = AlbumSummary(AlbumKey.Physical("external_primary", id), "P$id", 1, null, null, AlbumAvailability.Available)
    private fun folder(id: Long, name: String) = AlbumFolder(id, null, name, 0, 0, emptyList())
    private fun node(id: Long, parent: Long?, name: String) = AlbumFolderRules.Node(id, parent, name)

    @Test
    fun selectionTogglesAlbumsAndFoldersAndCountsBoth() {
        var selection = AlbumFolderSelection.None
        assertFalse(selection.active)
        selection = selection.toggleAlbum(AlbumKey.Virtual(1)).toggleFolder(7).toggleAlbum(AlbumKey.Physical("v", 2))
        assertEquals(3, selection.count)
        assertTrue(selection.active)
        selection = selection.toggleAlbum(AlbumKey.Virtual(1)).toggleFolder(7)
        assertEquals(setOf<AlbumKey>(AlbumKey.Physical("v", 2)), selection.albums)
        assertTrue(selection.folders.isEmpty())
    }

    @Test
    fun selectionDropsFoldersThatNoLongerExist() {
        val selection = AlbumFolderSelection(folders = setOf(1, 2, 3)).retain(setOf(2, 9))
        assertEquals(setOf(2L), selection.folders)
    }

    @Test
    fun groupedAlbumsAreHiddenFromTopLevelLists() {
        val albums = listOf(album(1), physical(2), album(3))
        val grouped = setOf<AlbumKey>(AlbumKey.Virtual(1), AlbumKey.Physical("external_primary", 2))
        assertEquals(listOf(album(3)), albums.withoutGrouped(grouped))
        assertEquals(albums, albums.withoutGrouped(emptySet()))
        // A virtual and a device album with the same number are different albums.
        assertEquals(listOf(album(2)), listOf(album(2)).withoutGrouped(setOf(AlbumKey.Physical("external_primary", 2))))
    }

    @Test
    fun foldersComeFirstByNameThenAlbumsKeepTheirOrder() {
        val entries = foldersFirst(listOf(folder(2, "trips"), folder(1, "Archive"), folder(3, "Zoo")), listOf(album(9), album(4)))
        assertEquals(
            listOf("Archive", "trips", "Zoo"),
            entries.filterIsInstance<AlbumFolderEntryUi.Folder>().map { it.folder.name },
        )
        assertTrue(entries.take(3).all { it is AlbumFolderEntryUi.Folder })
        assertEquals(listOf(9L, 4L), entries.drop(3).map { ((it as AlbumFolderEntryUi.Album).summary.key as AlbumKey.Virtual).albumId })
    }

    @Test
    fun previewSlotsGiveFoldersTheFirstTiles() {
        assertEquals(PreviewSlots(2, 4), previewSlots(2, 50, 6))
        assertEquals(PreviewSlots(6, 0), previewSlots(9, 50, 6))
        assertEquals(PreviewSlots(0, 3), previewSlots(0, 3, 6))
        assertEquals(PreviewSlots(1, 0), previewSlots(1, 0, 6))
    }

    @Test
    fun folderSummaryPrefersAlbumsThenSubfolders() {
        assertEquals(FolderSummary.Albums(4), albumFolderSummary(4, 2))
        assertEquals(FolderSummary.Folders(2), albumFolderSummary(0, 2))
        assertEquals(FolderSummary.Empty, albumFolderSummary(0, 0))
    }

    @Test
    fun breadcrumbListsTheParentsAndCollapsesLongPaths() {
        fun path(vararg names: String) = names.mapIndexed { i, n -> AlbumFolderRef(i + 1L, n) }
        assertNull(folderBreadcrumb(emptyList()))
        assertNull(folderBreadcrumb(path("Trips")))
        assertEquals("Trips", folderBreadcrumb(path("Trips", "2026")))
        assertEquals("Trips / 2026", folderBreadcrumb(path("Trips", "2026", "Alps")))
        assertEquals("… / b / c / d", folderBreadcrumb(path("a", "b", "c", "d", "e")))
    }

    @Test
    fun pickerListsTheTreeDepthFirstWithTheTopLevelOnTop() {
        val nodes = listOf(node(1, null, "Work"), node(2, null, "family"), node(3, 2, "Kids"), node(4, 3, "School"), node(5, 1, "Docs"))
        val entries = flattenFolderPicker(nodes)
        assertEquals(listOf<Long?>(null, 2, 3, 4, 1, 5), entries.map { it.folderId })
        assertEquals(listOf(0, 1, 2, 3, 1, 2), entries.map { it.depth })
        assertTrue(entries.all { it.enabled })
    }

    @Test
    fun pickerBlocksTheMovedFolderAndItsDescendants() {
        val nodes = listOf(node(1, null, "A"), node(2, 1, "B"), node(3, 2, "C"), node(4, null, "D"))
        val entries = flattenFolderPicker(nodes, movingFolders = setOf(2)).associateBy { it.folderId }
        assertTrue(entries.getValue(null).enabled)
        assertTrue(entries.getValue(1).enabled) // its current parent stays valid
        assertEquals(FolderPickerDisabled.MovedItself, entries.getValue(2).disabled)
        assertEquals(FolderPickerDisabled.MovedItself, entries.getValue(3).disabled)
        assertTrue(entries.getValue(4).enabled)
    }

    @Test
    fun pickerBlocksTargetsThatWouldExceedTheDepthCap() {
        val max = AlbumFolderRules.MAX_FOLDER_DEPTH
        // A chain of max folders, plus a separate folder X with one child Y (height 2) to move.
        val chain = (1..max).map { node(it.toLong(), if (it == 1) null else it - 1L, "c$it") }
        val moving = listOf(node(100, null, "X"), node(101, 100, "Y"))
        val moveSubtree = flattenFolderPicker(chain + moving, setOf(100)).associateBy { it.folderId }
        assertTrue(moveSubtree.getValue((max - 2).toLong()).enabled)
        assertEquals(FolderPickerDisabled.TooDeep, moveSubtree.getValue((max - 1).toLong()).disabled)
        assertEquals(FolderPickerDisabled.TooDeep, moveSubtree.getValue(max.toLong()).disabled)
        // Albums alone can go into a folder at the deepest level.
        assertTrue(flattenFolderPicker(chain).all { it.enabled })
    }

    @Test
    fun repositoryMessagesMapToInlineErrors() {
        fun messageOf(block: () -> Unit) = runCatching(block).exceptionOrNull()?.message
        assertEquals(AlbumFolderError.Blank, albumFolderError(messageOf { AlbumFolderRules.displayName("  ") }))
        assertEquals(AlbumFolderError.TooLong, albumFolderError(messageOf { AlbumFolderRules.displayName("x".repeat(AlbumFolderRules.MaxNameLength + 1)) }))
        assertEquals(AlbumFolderError.Duplicate, albumFolderError(messageOf { AlbumFolderRules.requireNoNameConflict("a", setOf("a")) }))
        assertEquals(AlbumFolderError.TooDeep, albumFolderError(messageOf { AlbumFolderRules.requireDepthAllowed(AlbumFolderRules.MAX_FOLDER_DEPTH) }))
        assertEquals(AlbumFolderError.IntoItself, albumFolderError(messageOf { AlbumFolderRules.requireMoveAllowed(1, 1, setOf(1), 1, 0) }))
        assertEquals(AlbumFolderError.IntoItself, albumFolderError(messageOf { AlbumFolderRules.requireMoveAllowed(1, 2, setOf(1, 2), 2, 0) }))
        assertEquals(AlbumFolderError.Failed, albumFolderError("Folder does not exist"))
        assertEquals(AlbumFolderError.Failed, albumFolderError(null))
    }
}
