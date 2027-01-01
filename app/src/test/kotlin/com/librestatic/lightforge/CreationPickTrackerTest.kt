package com.librestatic.lightforge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreationPickTrackerTest {
    private val tracker = CreationPickTracker()
    private fun keeps(count: Long) = tracker.keeps(PendingCreation.Memory, count)
    private fun pick(count: Long): Boolean { tracker.onPicked(count); return keeps(count) }

    @Test fun waitsForTheFirstPhoto() {
        assertTrue(keeps(0))
        assertTrue(keeps(0))
    }

    @Test fun unpickingTheLastPhotoKeepsChoosingEveryTime() {
        repeat(3) {
            assertTrue(pick(1))
            assertTrue(pick(2))
            assertTrue(pick(1))
            assertTrue(pick(0))
        }
    }

    @Test fun clearingOrUsingTheSelectionEndsTheCreation() {
        assertTrue(pick(1))
        assertFalse(keeps(0))
    }

    @Test fun anEarlierUnpickDoesNotExcuseALaterClear() {
        assertTrue(pick(1))
        assertTrue(pick(0))
        assertTrue(pick(1))
        assertFalse(keeps(0))
        // Unpicked and picked again before the count was seen at zero.
        assertTrue(pick(1))
        tracker.onPicked(0)
        assertTrue(pick(1))
        assertFalse(keeps(0))
    }

    @Test fun aGroupThatIsSelectedAfterTheTapCanStillBeCleared() {
        tracker.onPicked(0)
        assertTrue(keeps(3))
        assertFalse(keeps(0))
    }

    @Test fun aNewCreationStartsClean() {
        assertTrue(pick(1))
        assertTrue(tracker.keeps(null, 0))
        assertTrue(keeps(0))
    }

    @Test fun selectionsWithoutACreationNeverCancel() {
        assertTrue(tracker.keeps(null, 5))
        assertTrue(tracker.keeps(null, 0))
        assertTrue(keeps(0))
    }
}
