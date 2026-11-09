package com.librestatic.lightforge.feature.scheduledbackup

/** Plain description of a WorkManager periodic request, kept free of Android types. */
data class PeriodicPlan(
    val periodMinutes: Long,
    val flexMinutes: Long,
    val requiresUnmetered: Boolean,
    val requiresCharging: Boolean,
    val requiresBatteryNotLow: Boolean,
    val backoffInitialSeconds: Long = 30,
    val maxAttemptsPerWindow: Int = 5,
)

const val WORK_MANAGER_MIN_PERIOD_MINUTES = 15L

fun BackupSchedule.toPeriodicPlan(): PeriodicPlan? {
    if (!isPeriodic) return null
    val (period, flex) =
        when (frequency) {
            BackupFrequency.Manual -> return null
            BackupFrequency.Every12Hours -> 720L to 120L
            BackupFrequency.Daily -> 1440L to 240L
            BackupFrequency.Weekly -> 10080L to 720L
        }
    check(period >= WORK_MANAGER_MIN_PERIOD_MINUTES)
    return PeriodicPlan(
        periodMinutes = period,
        flexMinutes = flex,
        requiresUnmetered = unmeteredOnly,
        requiresCharging = chargingOnly,
        requiresBatteryNotLow = batteryNotLow,
    )
}

/** Estimate only: WorkManager may delay a run. Without a previous run the next one is "now". */
fun nextRunEstimate(lastRunAt: Long?, plan: PeriodicPlan, now: Long): Long? {
    if (lastRunAt == null) return now
    return maxOf(now, lastRunAt + plan.periodMinutes * 60_000L)
}
