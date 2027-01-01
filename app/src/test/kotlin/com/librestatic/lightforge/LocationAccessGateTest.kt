package com.librestatic.lightforge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationAccessGateTest {
    @Test fun grantedPermissionRunsImmediatelyWithoutAsking() {
        val gate = LocationAccessGate { true }
        var ran = 0
        gate.run { ran++ }
        assertEquals(1, ran)
        assertFalse(gate.request.value)
    }

    @Test fun missingPermissionAsksFirstAndContinuesAfterTheAnswer() {
        val gate = LocationAccessGate { false }
        var ran = 0
        gate.run { ran++ }
        assertEquals(0, ran)
        assertTrue(gate.request.value)
        gate.onAnswered()
        assertEquals(1, ran)
        assertFalse(gate.request.value)
    }

    @Test fun deniedPermissionIsAskedOnlyOnce() {
        val gate = LocationAccessGate { false }
        var ran = 0
        gate.run { ran++ }
        gate.onAnswered()
        gate.run { ran++ }
        assertEquals(2, ran)
        assertFalse(gate.request.value)
    }

    @Test fun aRefusalIsToldOnlyOnce() {
        val gate = LocationAccessGate { false }
        assertFalse("nothing was asked yet", gate.takeRefusalNotice())
        gate.run { }
        gate.onAnswered()
        assertTrue(gate.takeRefusalNotice())
        gate.run { }
        assertFalse(gate.takeRefusalNotice())
    }

    @Test fun aGrantedPermissionHasNoRefusalToTell() {
        var granted = false
        val gate = LocationAccessGate { granted }
        gate.run { }
        granted = true // the system can grant it without a dialog
        gate.onAnswered()
        assertFalse(gate.takeRefusalNotice())
    }

    @Test fun aSecondActionWhileTheDialogIsUpIsIgnored() {
        val gate = LocationAccessGate { false }
        val order = mutableListOf<Int>()
        gate.run { order += 1 }
        gate.run { order += 2 }
        gate.onAnswered()
        assertEquals(listOf(1), order)
    }
}
