package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerControlsRuleTest {
    private val rule = ViewerControlsRule()

    @Test
    fun `a video that was playing shows them when it stops`() {
        assertFalse(rule.shows("a", ready = false, playing = false))
        assertFalse(rule.shows("a", ready = true, playing = false))
        assertFalse(rule.shows("a", ready = true, playing = true))
        assertTrue(rule.shows("a", ready = true, playing = false))
        // Once: the person can hide them again while it is paused.
        assertFalse(rule.shows("a", ready = true, playing = false))
    }

    @Test
    fun `the next video does not while it opens`() {
        rule.shows("a", ready = true, playing = true)
        assertFalse(rule.shows("b", ready = false, playing = false))
        assertFalse(rule.shows("b", ready = true, playing = false))
        assertFalse(rule.shows("b", ready = true, playing = true))
    }

    @Test
    fun `loading again in the middle does not`() {
        rule.shows("a", ready = true, playing = true)
        assertFalse(rule.shows("a", ready = false, playing = false))
        assertFalse(rule.shows("a", ready = true, playing = true))
        assertTrue(rule.shows("a", ready = true, playing = false))
    }
}
