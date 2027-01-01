package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.selection.MediaQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerStackWindowTest {
    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun photo(id: Long) = TimelineMedia(key(id), MediaKind.Image, 1, id, 10, 10, 0)
    private fun window(vararg ids: Long) = ViewerMediaWindow(ids.map(::photo), hasPrevious = true, hasNext = false)
    private fun stack(id: String, main: Long, vararg ids: Long) = ViewerStack(id, key(main), ids.map(::photo))
    private fun ViewerMediaWindow.ids() = items.map { it.key.mediaStoreId }

    @Test
    fun aStackUnfoldsWhereItsMainPhotoIs() {
        val result = unfoldStacks(window(9, 5, 1), listOf(stack("s", 5, 2, 5, 8)))
        assertEquals(listOf(9L, 2L, 5L, 8L, 1L), result.ids())
        assertEquals(listOf("s"), result.stacks.map { it.id })
        assertTrue(result.hasPrevious)
        assertFalse(result.hasNext)
    }

    @Test
    fun changingTheMainPhotoKeepsTheOrderInsideTheStack() {
        val before = unfoldStacks(window(9, 5, 1), listOf(stack("s", 5, 2, 5, 8)))
        val after = unfoldStacks(window(9, 8, 1), listOf(stack("s", 8, 2, 5, 8)))
        assertEquals(before.ids(), after.ids())
    }

    @Test
    fun aStackIsPlacedOnceEvenIfTwoOfItsPhotosAreListed() {
        assertEquals(listOf(5L, 4L, 3L), unfoldStacks(window(5, 4, 3), listOf(stack("s", 5, 5, 4))).ids())
    }

    @Test
    fun neighbouringStacksUnfoldOneAfterTheOther() {
        val result = unfoldStacks(window(7, 4), listOf(stack("a", 7, 7, 6), stack("b", 4, 4, 3)))
        assertEquals(listOf(7L, 6L, 4L, 3L), result.ids())
    }

    @Test
    fun onlyThePhotosTimelineFoldsStacks() {
        assertTrue(MediaQuery().foldsStacks)
        assertTrue(MediaQuery(archiveMode = MediaQuery.ArchiveMode.Include).foldsStacks)
        assertFalse(MediaQuery(scope = MediaQuery.Scope.PhysicalAlbum("external_primary", 3)).foldsStacks)
        assertFalse(MediaQuery(trashedOnly = true).foldsStacks)
        assertFalse(MediaQuery(archiveMode = MediaQuery.ArchiveMode.Only).foldsStacks)
    }

    @Test
    fun foldedPagesBindOneArgumentPerPlaceholder() {
        val query = MediaQuery(kindFilter = MediaQuery.KindFilter.Images)
        for (side in ViewerPageSide.entries) {
            val plain = buildViewerPageQuery(query, photo(5), side, 5)
            val folded = buildViewerPageQuery(query, photo(5), side, 5, foldStacks = true)
            assertFalse(plain.sql, "photo_stack_members" in plain.sql)
            assertTrue(folded.sql, "photo_stack_members" in folded.sql)
            assertEquals(plain.sql.count { it == '?' }, plain.argCount)
            assertEquals(folded.sql.count { it == '?' }, folded.argCount)
        }
        val stacks = buildViewerStackQuery(query, listOf(key(1), key(2), MediaKey("card", 1)))
        assertEquals(stacks.sql.count { it == '?' }, stacks.argCount)
    }
}
