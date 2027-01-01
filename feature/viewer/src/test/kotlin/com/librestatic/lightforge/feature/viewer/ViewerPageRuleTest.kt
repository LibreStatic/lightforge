package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerPageRuleTest {
    private val rule = ViewerPageRule("a")

    @Test
    fun `a late answer for the page before does not bring it back`() {
        assertTrue(rule.settled("b"))
        // Already on the way to the next one when the answer comes.
        assertFalse(rule.moves("b", shown = "c", shownIsListed = true))
        assertTrue(rule.settled("c"))
        assertFalse(rule.moves("c", shown = "c", shownIsListed = true))
    }

    @Test
    fun `quick swipes both ways end on the last page whatever order the answers come in`() {
        val pages = listOf("b", "c", "d", "c", "b", "a", "b")
        pages.forEach { assertTrue(rule.settled(it)) }
        var shown = "b"
        listOf("b", "c", "d", "c", "b", "a", "b").forEach { if (rule.moves(it, shown, true)) shown = it }
        assertEquals("b", shown)
    }

    @Test
    fun `answers that were skipped are forgotten with the one that came`() {
        listOf("b", "c", "d").forEach(rule::settled)
        assertFalse(rule.moves("d", shown = "d", shownIsListed = true))
        // Later, something else chooses one of them.
        assertTrue(rule.moves("b", shown = "d", shownIsListed = true))
    }

    @Test
    fun `a choice from outside moves the pages and is not reported back`() {
        rule.settled("b")
        rule.chosen("f")
        assertFalse(rule.moves("b", shown = "b", shownIsListed = true))
        assertTrue(rule.moves("f", shown = "b", shownIsListed = true))
        assertFalse(rule.settled("f"))
    }

    @Test
    fun `another window of the list keeps the photo on screen`() {
        rule.settled("b")
        assertFalse(rule.moves("b", shown = "b", shownIsListed = true))
        // The list is replaced during a drag to the next one.
        assertFalse(rule.moves("b", shown = "c", shownIsListed = true))
        assertTrue(rule.settled("c"))
    }

    @Test
    fun `a deleted photo gives way to its neighbour`() {
        rule.settled("b")
        rule.moves("b", shown = "b", shownIsListed = true)
        assertTrue(rule.moves("c", shown = "b", shownIsListed = false))
        assertFalse(rule.settled("c"))
        // Even one that was seen a moment ago.
        rule.settled("d")
        assertTrue(rule.moves("c", shown = "d", shownIsListed = false))
    }

    @Test
    fun `the first list comes after the viewer opened`() {
        assertTrue(rule.moves("a", shown = null, shownIsListed = false))
        assertFalse(rule.settled("a"))
    }
}
