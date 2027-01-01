package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionLayoutTest {
    @Test fun nothingSavedStartsWithTheDefaultOrder() {
        val layout = collectionLayoutOf(emptyList(), emptySet())
        assertEquals(listOf("favorites", "people", "places", "archive", ServerAlbumsShortcut, "trash"), layout.shortcuts.take(6))
        assertEquals(listOf("virtual-albums", "physical-albums", "remote-albums", PetsSection, "memories"), layout.sections)
        assertEquals(19, layout.shortcuts.size)
    }

    /** What versions before the shortcut to the albums from servers saved after any change. */
    private val savedBefore = listOf(
        "trash", "favorites", "people", "places", "archive", "documents", "qr-codes", "cleanup", "all-memories", "create-album",
        "private-album", "memory-controls", "smart-albums", "photo-stacks", "pdf-studio", "collage", "import-device", "local-analysis",
        "virtual-albums", "physical-albums", "remote-albums", "dogs", "cats", "memories",
    )

    @Test fun theNewShortcutDoesNotChangeWhatWasArranged() {
        val layout = collectionLayoutOf(savedBefore, emptySet())
        assertEquals(savedBefore.take(18) + ServerAlbumsShortcut, layout.shortcuts)
        assertEquals(emptySet<String>(), layout.hidden)
    }

    @Test fun shortcutsHiddenBeforeDoNotLeaveGaps() {
        val hidden = setOf("favorites", "places", "remote-albums")
        val layout = collectionLayoutOf(savedBefore, hidden)
        assertEquals(listOf("trash", "people", "archive", "documents"), homeShortcuts(layout.shortcuts, 6) { it in layout.hidden }.take(4))
        assertEquals("Hidden ones are kept, at the end", listOf("favorites", "places"), layout.shortcuts.takeLast(2))
        assertEquals(hidden, layout.hidden)
        assertEquals("The section keeps its place", "remote-albums", layout.sections[2])
        // Once saved by this version the order is the person's, whatever is hidden.
        assertEquals(layout, collectionLayoutOf(layout.savedOrder(savedBefore), layout.savedHidden(hidden)))
    }

    @Test fun hidingAShortcutLeavesFewerAtHome() {
        val start = collectionLayoutOf(emptyList(), emptySet())
        val next = start.toggled(ServerAlbumsShortcut).toggled("trash")
        val saved = collectionLayoutOf(next.savedOrder(emptyList()), next.savedHidden(emptySet()))
        assertEquals(listOf("favorites", "people", "places", "archive"), homeShortcuts(saved.shortcuts, 6) { it in saved.hidden })
        assertFalse("The section is hidden apart", "remote-albums" in saved.hidden)
    }

    @Test fun anOrderSavedBeforeIsKept() {
        val saved = listOf("documents", "qr-codes", "memories", "people", "virtual-albums", "cats")
        val layout = collectionLayoutOf(saved, setOf("people"))
        assertEquals(listOf("documents", "qr-codes"), layout.shortcuts.take(2))
        assertEquals("Hidden, so it takes no place at home", "people", layout.shortcuts.last())
        assertEquals(listOf("memories", "virtual-albums", PetsSection, "physical-albums", "remote-albums"), layout.sections)
        assertEquals(setOf("people"), layout.hidden)
    }

    @Test fun petsMoveAndHideTogether() {
        val start = collectionLayoutOf(emptyList(), setOf("dogs"))
        assertFalse("One of them is still shown", PetsSection in start.hidden)
        val next = start.toggled(PetsSection).moved(PetsSection, "virtual-albums")
        assertEquals(setOf("dogs", "cats"), next.savedHidden(setOf("dogs")))
        assertEquals(listOf("dogs", "cats", "virtual-albums"), next.savedOrder(emptyList()).drop(19).take(3))
        assertTrue(PetsSection in collectionLayoutOf(emptyList(), setOf("dogs", "cats")).hidden)
    }

    @Test fun namesFromANewerVersionSurvive() {
        val layout = collectionLayoutOf(listOf("future", "trash"), setOf("future-hidden"))
        assertEquals("future", layout.savedOrder(listOf("future", "trash")).last())
        assertEquals(setOf("future-hidden"), layout.savedHidden(setOf("future-hidden")))
    }

    @Test fun savingAndReadingGivesTheSameLayout() {
        val layout = collectionLayoutOf(emptyList(), emptySet()).moved("trash", "favorites").moved("memories", "virtual-albums").toggled("collage")
        assertEquals(layout, collectionLayoutOf(layout.savedOrder(emptyList()), layout.savedHidden(emptySet())))
    }

    @Test fun shortcutsFillEvenRows() {
        assertEquals(2, collectionShortcutColumns(379.dp, 1f))
        assertEquals(4, collectionShortcutColumns(821.dp, 1f))
        assertEquals("Very large text gets the whole width", 1, collectionShortcutColumns(379.dp, 2f))
        assertEquals(listOf(6, 6, 6, 8), (1..4).map(::collectionShortcutLimit))
    }
}
