package com.librestatic.lightforge.feature.collections

import androidx.compose.runtime.saveable.SaverScope
import com.librestatic.lightforge.core.model.MediaKey
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualMomentEditsTest {
    @Test
    fun aScreenshotPickedByHandIsIncludedFromTheStart() {
        assertEquals(true, handPickedMemoryEdits(special = true).includeSpecial)
        // Nothing to include: the screen keeps deciding, and an untouched draft can be restored.
        assertEquals(null, handPickedMemoryEdits(special = false).includeSpecial)
    }

    private val scope = SaverScope { true }

    private fun edited(title: String) = ManualMomentEdits().apply {
        this.title = title
        includeSpecial = true
        order = listOf("b", "a")
        cover = "a"
    }

    private fun saved(edits: ManualMomentEdits) = with(manualMomentEditsSaver(edits)) { scope.save(edits)!! }

    @Test fun aRestoredAppGetsTheDraftBack() {
        val live = ManualMomentEdits()
        val restored = manualMomentEditsSaver(live).restore(saved(edited("Trip")))
        assertEquals(live, restored)
        assertEquals(listOf("Trip", true, listOf("b", "a"), "a"), listOf(live.title, live.includeSpecial, live.order, live.cover))
    }

    @Test fun anOlderCopyNeverReplacesTheLiveDraft() {
        val live = edited("New title")
        manualMomentEditsSaver(live).restore(saved(edited("Old title")))
        assertEquals("New title", live.title)
    }

    @Test fun aDraftSavedBeforeCoversCouldBeChosenStillOpens() {
        val live = ManualMomentEdits()
        manualMomentEditsSaver(live).restore(arrayListOf("Trip", null, arrayListOf("b", "a")))
        assertEquals(listOf(listOf("b", "a"), null), listOf(live.order, live.cover))
    }

    @Test fun photosAddedGoLastAndOnesTakenOutCanComeBack() {
        fun key(id: Long) = MediaKey("v", id)
        val edits = ManualMomentEdits()
        val sources = listOf(key(1), key(2), key(3))
        assertEquals(sources, edits.keys(sources))
        edits.order = listOf("v:3", "v:1")
        assertEquals(listOf(key(1), key(3)), edits.keys(sources))
        edits.append(sources, listOf(key(2), key(9)), special = false)
        assertEquals(listOf("v:3", "v:1", "v:2", "v:9"), edits.order)
        assertEquals(null, edits.includeSpecial)
        edits.append(sources + key(9), listOf(key(10)), special = true)
        assertEquals(true, edits.includeSpecial)
    }

    @Test fun aSavedMemoryIsUntouchedUntilSomethingChanges() {
        val edits = momentEdits("Trip", includeSpecial = true, cover = MediaKey("v", 1))
        assertEquals(true, edits.untouched)
        edits.title = "Trip 2"
        assertEquals(false, edits.untouched)
        edits.title = "Trip"
        assertEquals(true, edits.untouched)
    }

    @Test fun anUntouchedDraftStaysUntouched() {
        val live = ManualMomentEdits()
        manualMomentEditsSaver(live).restore(saved(ManualMomentEdits()))
        assertEquals(true, live.untouched)
    }
}
