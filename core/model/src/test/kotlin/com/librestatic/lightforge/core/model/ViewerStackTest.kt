package com.librestatic.lightforge.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerStackTest {
    private fun key(id: Long) = MediaKey("external_primary", id)
    private fun photo(id: Long) = TimelineMedia(key(id), MediaKind.Image, 1, id, 10, 10, 0)
    private val stack = ViewerStack("s", key(2), listOf(photo(1), photo(2), photo(3)))

    @Test
    fun othersNeverIncludeTheKeptPhoto() {
        assertEquals(listOf(key(1), key(3)), stack.othersThan(key(2)).map { it.key })
        assertEquals(listOf(key(2), key(3)), stack.othersThan(key(1)).map { it.key })
    }

    @Test
    fun nothingIsDiscardedForAPhotoOutsideTheStack() {
        assertTrue(stack.othersThan(key(9)).isEmpty())
    }

    @Test
    fun losingTheMainPhotoPromotesTheFirstOne() {
        assertEquals(key(1), stack.without(setOf(key(2)))?.main)
        assertEquals(key(2), stack.without(setOf(key(1)))?.main)
    }

    @Test
    fun onePhotoLeftIsNoStack() {
        assertNull(stack.without(setOf(key(1), key(2))))
        assertSame(stack, stack.without(setOf(key(9))))
        assertNull(ViewerStack.of("s", key(1), listOf(photo(1))))
    }

    @Test
    fun hiddenCoverFallsBackToTheFirstPhoto() {
        assertEquals(key(4), ViewerStack.of("s", key(9), listOf(photo(4), photo(5)))?.main)
    }

    @Test
    fun findsTheStackOfAPhoto() {
        assertSame(stack, listOf(stack).holding(key(3)))
        assertNull(listOf(stack).holding(key(7)))
        assertNull(listOf(stack).holding(null))
    }
}
