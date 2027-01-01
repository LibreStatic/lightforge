package com.librestatic.lightforge.core.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationPanelBehaviorTest {
    private val rules = NavigationPanelRules()

    private fun NavigationPanelState.shown(
        with: NavigationPanelRules = rules,
        assisted: Boolean = false,
        focused: Boolean = false,
    ) = appearance(with, assisted, focused)

    @Test
    fun namesShowAndFoldByTimeOrTouch() {
        val open = NavigationPanelState().showNames()
        assertTrue(open.shown().expanded)
        assertFalse(open.namesTimedOut().shown().expanded)
        assertFalse(open.contentTouched().shown().expanded)
    }

    @Test
    fun smallMovementsChangeNothing() {
        var state = NavigationPanelState().showNames()
        state = state.scrolled(rules, consumed = 3f, leftover = 0f).scrolled(rules, consumed = -3f, leftover = 0f)
        assertEquals(NavigationPanelAppearance(visible = true, dimmed = false, expanded = true), state.shown())
    }

    @Test
    fun scrollingFoldsAndFadesThenPutsAway() {
        val started = NavigationPanelState().showNames().scrolled(rules, consumed = 12f, leftover = 0f)
        assertEquals(NavigationPanelAppearance(visible = true, dimmed = true, expanded = false), started.shown())
        val further = started.scrolled(rules, consumed = 60f, leftover = 0f)
        assertFalse(further.shown().visible)
        // It stays away once the finger is lifted, until something brings it back.
        assertFalse(further.scrollStopped().shown().visible)
    }

    @Test
    fun scrollingUpBringsItBackFolded() {
        val away = NavigationPanelState().scrolled(rules, consumed = 100f, leftover = 0f).scrollStopped()
        val small = away.scrolled(rules, consumed = -12f, leftover = 0f)
        assertFalse(small.shown().visible)
        val back = small.scrolled(rules, consumed = -20f, leftover = 0f).scrollStopped()
        assertEquals(NavigationPanelAppearance(visible = true, dimmed = false, expanded = false), back.shown())
    }

    @Test
    fun reachingTheTopBringsItBack() {
        val away = NavigationPanelState().scrolled(rules, consumed = 100f, leftover = 0f).scrollStopped()
        assertTrue(away.scrolled(rules, consumed = 0f, leftover = -5f).shown().visible)
    }

    @Test
    fun aListThatCannotScrollKeepsIt() {
        val state = NavigationPanelState()
            .scrolled(rules, consumed = 0f, leftover = 200f)
            .scrolled(rules, consumed = 0f, leftover = -200f)
        assertEquals(NavigationPanelAppearance(visible = true, dimmed = false, expanded = false), state.shown())
    }

    @Test
    fun onlyDimAndKeepNeverPutItAway() {
        val dim = rules.copy(onScroll = NavigationPanelScrollBehavior.Dim)
        val dimmed = NavigationPanelState().scrolled(dim, consumed = 300f, leftover = 0f)
        assertEquals(NavigationPanelAppearance(visible = true, dimmed = true, expanded = false), dimmed.shown(dim))
        assertFalse(dimmed.scrollStopped().shown(dim).dimmed)
        val keep = rules.copy(onScroll = NavigationPanelScrollBehavior.Keep)
        val kept = NavigationPanelState().scrolled(keep, consumed = 300f, leftover = 0f)
        assertEquals(NavigationPanelAppearance(visible = true, dimmed = false, expanded = false), kept.shown(keep))
    }

    @Test
    fun choosingToKeepItBringsBackAPanelAlreadyPutAway() {
        val away = NavigationPanelState().scrolled(rules, consumed = 100f, leftover = 0f)
        assertTrue(away.shown(rules.copy(onScroll = NavigationPanelScrollBehavior.Keep)).visible)
    }

    @Test
    fun idleFadesUntilAnyTouch() {
        val idle = NavigationPanelState().idleTimedOut(rules)
        assertTrue(idle.shown().dimmed)
        assertFalse(idle.contentTouched().shown().dimmed)
        assertFalse(idle.panelTouched().shown().dimmed)
        val never = rules.copy(dimWhenIdle = false)
        assertFalse(NavigationPanelState().idleTimedOut(never).shown(never).dimmed)
    }

    @Test
    fun anotherScreenShowsItInFull() {
        val away = NavigationPanelState().scrolled(rules, consumed = 100f, leftover = 0f)
        assertEquals(
            NavigationPanelAppearance(visible = true, dimmed = false, expanded = false),
            away.screenChanged().shown(),
        )
    }

    @Test
    fun screenReadersSwitchAccessAndKeyboardKeepItInView() {
        val away = NavigationPanelState().scrolled(rules, consumed = 100f, leftover = 0f).idleTimedOut(rules)
        listOf(away.shown(assisted = true), away.shown(focused = true)).forEach {
            assertTrue(it.visible)
            assertFalse(it.dimmed)
        }
    }
}
