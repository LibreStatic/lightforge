package com.librestatic.lightforge.feature.photos

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ReturningHeaderTest {
    private val far = 100_000
    private val header = ReturningHeaderState().apply {
        height = 100
        still = true
    }

    private fun drag(y: Float) {
        header.onPostScroll(Offset(0f, y), Offset.Zero, NestedScrollSource.UserInput)
    }

    @Test
    fun itFollowsTheFingerWhereverTheListIs() {
        drag(-300f)
        assertEquals(-100f, header.top(far), 0f)
        drag(30f)
        assertEquals(-70f, header.top(far), 0f)
        drag(20f)
        assertEquals(-50f, header.top(far), 0f)
        drag(-10f)
        assertEquals(-60f, header.top(far), 0f)
        drag(500f)
        assertEquals(0f, header.top(far), 0f)
    }

    @Test
    fun aShortPullBringsItAndAnotherTakesItAway() = runBlocking {
        drag(-300f)
        drag(20f)
        header.onPostFling(Velocity.Zero, Velocity.Zero)
        assertEquals(0f, header.top(far), 0f)
        drag(-20f)
        header.onPostFling(Velocity.Zero, Velocity.Zero)
        assertEquals(-100f, header.top(far), 0f)
        // A finger that is not quite still.
        drag(5f)
        header.onPostFling(Velocity.Zero, Velocity.Zero)
        assertEquals(-100f, header.top(far), 0f)
    }

    @Test
    fun thereIsNeverAHoleAboveTheFirstRow() {
        drag(-300f)
        assertEquals(-100f, header.top(far), 0f)
        // The list went back to its start by itself.
        assertEquals(-40f, header.top(40), 0f)
        assertEquals(0f, header.top(0), 0f)
    }

    @Test
    fun whatIsNeededInSightStaysInSight() {
        drag(-300f)
        header.held = true
        assertEquals(0f, header.top(far), 0f)
        header.held = false
        assertEquals(-100f, header.top(far), 0f)
    }

    @Test
    fun aListThatMovesByItselfLeavesItAsItIs() {
        drag(-300f)
        header.onPostScroll(Offset.Zero, Offset(0f, 80f), NestedScrollSource.UserInput)
        assertEquals(-100f, header.top(far), 0f)
    }
}
