package com.librestatic.lightforge

import android.app.Application
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.librestatic.lightforge.feature.scheduledbackup.BackupFrequency
import com.librestatic.lightforge.feature.scheduledbackup.BackupSchedule
import com.librestatic.lightforge.feature.scheduledbackup.BackupStatus
import com.librestatic.lightforge.feature.scheduledbackup.BackupScheduleStore
import com.librestatic.lightforge.feature.scheduledbackup.FileBackupStatusStore
import com.librestatic.lightforge.feature.scheduledbackup.toPeriodicPlan
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Process-wide stores, shared by the worker and the UI so one StateFlow feeds both. */
internal object ScheduledBackupStores {
    private var schedule: BackupScheduleStore? = null
    private var status: FileBackupStatusStore? = null

    fun dir(context: Context): File = File(context.applicationContext.filesDir, "scheduled-backup")

    @Synchronized
    fun schedule(context: Context): BackupScheduleStore =
        schedule ?: BackupScheduleStore(File(dir(context).apply { mkdirs() }, "schedule.txt")).also { schedule = it }

    @Synchronized
    fun status(context: Context): FileBackupStatusStore =
        status ?: FileBackupStatusStore(File(dir(context).apply { mkdirs() }, "status.txt")).also { status = it }

    /** The stored status with [BackupStatus.nextRunAt] taken from WorkManager's real schedule. */
    fun statusFlow(context: Context): Flow<BackupStatus> =
        combine(status(context).status, ScheduledBackupInstaller.nextRunAt(context)) { s, next ->
            s.copy(nextRunAt = next)
        }
}

internal object ScheduledBackupInstaller {
    const val PeriodicName = "scheduled-backup"
    const val NowName = "scheduled-backup-now"
    const val ManualKey = "manual"

    /** Idempotent: enqueues, updates or cancels the periodic work to match [schedule]. */
    fun apply(context: Context, schedule: BackupSchedule) {
        val manager = WorkManager.getInstance(context)
        val plan = schedule.toPeriodicPlan()
        if (plan == null) {
            manager.cancelUniqueWork(PeriodicName)
            return
        }
        val constraints =
            Constraints.Builder()
                .setRequiredNetworkType(
                    if (plan.requiresUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED
                )
                .setRequiresCharging(plan.requiresCharging)
                .setRequiresBatteryNotLow(plan.requiresBatteryNotLow)
                .build()
        manager.enqueueUniquePeriodicWork(
            PeriodicName,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<GalleryScheduledBackupWorker>(
                    plan.periodMinutes,
                    TimeUnit.MINUTES,
                    plan.flexMinutes,
                    TimeUnit.MINUTES,
                )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, plan.backoffInitialSeconds, TimeUnit.SECONDS)
                .build(),
        )
    }

    /** When WorkManager will next start the periodic work; null when none is enqueued (Manual, disabled). */
    fun nextRunAt(context: Context): Flow<Long?> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(PeriodicName)
            .map { infos -> nextRunAtOf(infos) }
            .distinctUntilChanged()

    /** One run now, whatever the schedule says; only a network is required. */
    fun backUpNow(context: Context) {
        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                NowName,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<GalleryScheduledBackupWorker>()
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                    )
                    .setInputData(workDataOf(ManualKey to true))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build(),
            )
    }

    /** Re-applies the saved schedule at app start; Manual or disabled does nothing. */
    fun install(context: Context) {
        if (Application.getProcessName() != context.packageName) return
        val schedule = ScheduledBackupStores.schedule(context).schedule.value
        if (schedule.isPeriodic && schedule.frequency != BackupFrequency.Manual) apply(context, schedule)
    }
}

/** The earliest valid next schedule time of the enqueued or running periodic work, if any. */
internal fun nextRunAtOf(infos: List<WorkInfo>): Long? =
    infos
        .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        .map { it.nextScheduleTimeMillis }
        .filter { it != Long.MAX_VALUE }
        .minOrNull()
