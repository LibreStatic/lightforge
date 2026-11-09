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

    @Test fun aSecondActionWhileTheDialogIsUpIsIgnored() {
        val gate = LocationAccessGate { false }
        val order = mutableListOf<Int>()
        gate.run { order += 1 }
        gate.run { order += 2 }
        gate.onAnswered()
        assertEquals(listOf(1), order)
    }
}
