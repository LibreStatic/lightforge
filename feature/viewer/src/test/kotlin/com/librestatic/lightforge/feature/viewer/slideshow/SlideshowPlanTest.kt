package com.librestatic.lightforge.feature.viewer.slideshow

import com.librestatic.lightforge.core.preferences.SlideshowTransition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideshowPlanTest {
    private val source = listOf(
        SlideshowEntry("a", false),
        SlideshowEntry("b", true),
        SlideshowEntry("c", false),
        SlideshowEntry("d", false),
    )

    private fun plan(
        shuffle: Boolean = false,
        includeVideos: Boolean = true,
        repeat: Boolean = true,
        startId: String? = null,
        seed: Long = 7L,
        items: List<SlideshowEntry> = source,
    ) = SlideshowPlan(items, shuffle, includeVideos, repeat, seed, startId)

    @Test
    fun recreatingAStartingSlideDoesNotReshuffleTheRemainingItems() {
        val previous = plan(shuffle = true, startId = "c")
        val current = requireNotNull(previous.idAt(2))
        val restored = SlideshowPlan(source, true, true, true, 7L, startId = "c", resumeId = current)
        assertEquals(previous.entries, restored.entries)
        assertEquals(2, restored.startIndex)
    }

    @Test
    fun restoringWithoutVideosMovesToTheNextPhoto() {
        val restored = SlideshowPlan(source, false, false, true, startId = "a", resumeId = "b")
        assertEquals("c", restored.idAt(restored.startIndex))
    }

    @Test
    fun keepsSourceOrderAndStartsAtTheGivenItem() {
        val plan = plan(startId = "c")
        assertEquals(listOf("a", "b", "c", "d"), plan.entries.map { it.id })
        assertEquals(2, plan.startIndex)
    }

    @Test
    fun dropsVideosWhenNotIncluded() {
        val plan = plan(includeVideos = false)
        assertEquals(listOf("a", "c", "d"), plan.entries.map { it.id })
        assertFalse(plan.hasVideos)
    }

    @Test
    fun startingOnAFilteredVideoFallsToTheNextKeptItem() {
        val plan = plan(includeVideos = false, startId = "b")
        assertEquals("c", plan.idAt(plan.startIndex))
    }

    @Test
    fun startingOnATrailingFilteredVideoFallsBackToThePreviousKeptItem() {
        val items = listOf(SlideshowEntry("a", false), SlideshowEntry("v", true))
        val plan = plan(includeVideos = false, startId = "v", items = items)
        assertEquals("a", plan.idAt(plan.startIndex))
    }

    @Test
    fun shuffleIsDeterministicForASeedAndKeepsEveryItemOnce() {
        val first = plan(shuffle = true, seed = 42L)
        val second = plan(shuffle = true, seed = 42L)
        assertEquals(first.entries, second.entries)
        assertEquals(source.toSet(), first.entries.toSet())
        assertEquals(source.size, first.size)
    }

    @Test
    fun shuffleStartsWithTheChosenItem() {
        val plan = plan(shuffle = true, startId = "d", seed = 3L)
        assertEquals(0, plan.startIndex)
        assertEquals("d", plan.entries.first().id)
        assertEquals(source.toSet(), plan.entries.toSet())
    }

    @Test
    fun duplicateIdsAreCollapsed() {
        val plan = plan(items = source + SlideshowEntry("a", false))
        assertEquals(4, plan.size)
    }

    @Test
    fun repeatWrapsInBothDirections() {
        val plan = plan(repeat = true)
        assertEquals(1, plan.next(0))
        assertEquals(0, plan.next(3))
        assertEquals(3, plan.previous(0))
        assertEquals(2, plan.previous(3))
    }

    @Test
    fun withoutRepeatTheEndsStop() {
        val plan = plan(repeat = false)
        assertNull(plan.next(3))
        assertNull(plan.previous(0))
        assertEquals(3, plan.next(2))
    }

    @Test
    fun emptyPlanHasNoNeighbours() {
        val plan = plan(items = emptyList())
        assertTrue(plan.isEmpty)
        assertNull(plan.next(0))
        assertNull(plan.previous(0))
        assertNull(plan.idAt(0))
    }

    @Test
    fun kenBurnsFallsBackToFadeWhenAnimationsAreOff() {
        assertEquals(SlideshowTransition.Fade, effectiveTransition(SlideshowTransition.KenBurns, 0f))
        assertEquals(SlideshowTransition.KenBurns, effectiveTransition(SlideshowTransition.KenBurns, 1f))
        assertEquals(SlideshowTransition.Fade, effectiveTransition(SlideshowTransition.Fade, 1f))
        assertFalse(kenBurnsEnabled(0f))
        assertTrue(kenBurnsEnabled(0.5f))
    }
}
