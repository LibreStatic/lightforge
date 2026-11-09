package com.librestatic.lightforge.feature.scheduledbackup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTests {
    private fun sched(f: BackupFrequency, enabled: Boolean = true, profile: String? = "p") =
        BackupSchedule(enabled = enabled, frequency = f, profileId = profile)

    @Test
    fun frequencies_map_to_periods() {
        val h12 = sched(BackupFrequency.Every12Hours).toPeriodicPlan()!!
        assertEquals(720L, h12.periodMinutes); assertEquals(120L, h12.flexMinutes)
        val d = sched(BackupFrequency.Daily).toPeriodicPlan()!!
        assertEquals(1440L, d.periodMinutes); assertEquals(240L, d.flexMinutes)
        val w = sched(BackupFrequency.Weekly).toPeriodicPlan()!!
        assertEquals(10080L, w.periodMinutes); assertEquals(720L, w.flexMinutes)
        assertEquals(30L, w.backoffInitialSeconds); assertEquals(5, w.maxAttemptsPerWindow)
        assertTrue(w.periodMinutes >= WORK_MANAGER_MIN_PERIOD_MINUTES)
    }

    @Test
    fun not_periodic_maps_to_null() {
        assertNull(sched(BackupFrequency.Manual).toPeriodicPlan())
        assertNull(sched(BackupFrequency.Daily, enabled = false).toPeriodicPlan())
        assertNull(sched(BackupFrequency.Daily, profile = null).toPeriodicPlan())
        assertFalse(BackupSchedule().isPeriodic)
        assertTrue(sched(BackupFrequency.Daily).isPeriodic)
    }

    @Test
    fun constraints_pass_through() {
        val p = sched(BackupFrequency.Daily).copy(
            unmeteredOnly = false, chargingOnly = true, batteryNotLow = false).toPeriodicPlan()!!
        assertFalse(p.requiresUnmetered); assertTrue(p.requiresCharging); assertFalse(p.requiresBatteryNotLow)
        val q = sched(BackupFrequency.Daily).toPeriodicPlan()!!
        assertTrue(q.requiresUnmetered && q.requiresCharging && q.requiresBatteryNotLow)
    }

    @Test
    fun next_run_estimate() {
        val plan = sched(BackupFrequency.Daily).toPeriodicPlan()!!
        assertEquals(5_000L, nextRunEstimate(null, plan, 5_000L))
        assertEquals(1_000L + 1440 * 60_000L, nextRunEstimate(1_000L, plan, 2_000L))
        assertEquals(10_000_000_000L, nextRunEstimate(1_000L, plan, 10_000_000_000L))
    }
}
