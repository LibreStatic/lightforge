package com.librestatic.lightforge

import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class InterruptionKindTest {
    @Test
    fun timeout_reason_with_items_left_is_timeout() {
        assertEquals(
            InterruptionKind.Timeout,
            interruptionKind(WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT, 5),
        )
    }

    @Test
    fun other_reasons_are_generic() {
        assertEquals(InterruptionKind.Generic, interruptionKind(WorkInfo.STOP_REASON_CONSTRAINT_CHARGING, 5))
        assertEquals(InterruptionKind.Generic, interruptionKind(WorkInfo.STOP_REASON_UNKNOWN, 1))
    }

    @Test
    fun nothing_left_wins() {
        assertEquals(
            InterruptionKind.NothingLeft,
            interruptionKind(WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT, 0),
        )
    }
}
