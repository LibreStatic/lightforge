package com.librestatic.lightforge.feature.viewer

import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ViewerStackNavigationTest {
    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun photo(id: Long) = TimelineMedia(key(id), MediaKind.Image, 1, id, 10, 10, 0)
    private val items = listOf(9L, 5L, 6L, 7L, 1L).map(::photo)
    private val stack = ViewerStack("s", key(6), listOf(5L, 6L, 7L).map(::photo))

    @Test
    fun removingAPhotoStaysInItsStack() {
        assertEquals(key(6), viewerNeighbourAfterRemoval(items, stack, key(5))?.key)
        assertEquals(key(6), viewerNeighbourAfterRemoval(items, stack, key(7))?.key)
    }

    @Test
    fun removingAPhotoOutsideAStackMovesThroughTheLibrary() {
        assertEquals(key(5), viewerNeighbourAfterRemoval(items, null, key(9))?.key)
        assertEquals(key(7), viewerNeighbourAfterRemoval(items, null, key(1))?.key)
        assertNull(viewerNeighbourAfterRemoval(listOf(photo(1)), null, key(1)))
    }

    @Test
    fun hiddenPhotosLeaveTheStackAndTheShownOneStays() {
        val state = ViewerUiState(items, currentIndex = 2, stacks = listOf(stack))
        val next = state.withoutHidden(setOf(key(5), key(6)))
        assertEquals(listOf(9L, 6L, 7L, 1L), next.items.map { it.key.mediaStoreId })
        assertEquals(key(6), next.current?.key)
        assertEquals(listOf(6L, 7L), next.stacks.single().photos.map { it.key.mediaStoreId })
    }

    @Test
    fun keepingOnePhotoEndsTheStack() {
        val state = ViewerUiState(items, currentIndex = 2, stacks = listOf(stack))
        val next = state.withoutHidden(setOf(key(5), key(7)))
        assertEquals(key(6), next.current?.key)
        assertEquals(emptyList<ViewerStack>(), next.stacks)
    }

    @Test
    fun nothingHiddenKeepsTheSameState() {
        val state = ViewerUiState(items, currentIndex = 0, stacks = listOf(stack))
        assertSame(state, state.withoutHidden(setOf(key(77))))
    }
}
