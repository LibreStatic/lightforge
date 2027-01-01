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
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import com.librestatic.lightforge.feature.scheduledbackup.BackupSchedule
import com.librestatic.lightforge.feature.scheduledbackup.BackupRunState
import com.librestatic.lightforge.feature.scheduledbackup.BackupStatus
import com.librestatic.lightforge.feature.scheduledbackup.ServerBackupStores
import com.librestatic.lightforge.feature.scheduledbackup.toPeriodicPlan
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Process-wide stores, shared by the worker and the UI so one StateFlow feeds both. */
internal object ScheduledBackupStores {
    @Volatile private var stores: ServerBackupStores? = null

    private fun dir(context: Context): File = File(context.applicationContext.filesDir, "scheduled-backup")

    fun of(context: Context): ServerBackupStores =
        stores ?: synchronized(this) { stores ?: ServerBackupStores(dir(context)).also { stores = it } }

    /** Photos picked for one run: a file, because a long list does not fit in the work's own data. */
    fun chosen(context: Context, id: String): File = File(dir(context), "chosen-${UUID.fromString(id)}.txt")

    /** The stored status with [BackupStatus.nextRunAt] taken from WorkManager's real schedule. */
    fun statusFlow(context: Context, server: String): Flow<BackupStatus> =
        combine(
            of(context).status(server).status,
            ScheduledBackupInstaller.nextRunAt(context, server),
            ScheduledBackupInstaller.waiting(context, server),
        ) { status, next, waiting ->
            val idle = status.state != BackupRunState.Running
            status.copy(
                nextRunAt = next,
                waiting = waiting != null && idle,
                waitingForWifi = waiting == NetworkType.UNMETERED && idle,
            )
        }
}

internal object ScheduledBackupInstaller {
    const val ServerKey = "server"
    const val ChosenKey = "chosen"

    /** The only schedule that earlier versions had. */
    private const val SingleName = "scheduled-backup"

    private fun periodicName(server: String) = "server-backup-$server"

    private fun nowName(server: String) = "server-backup-now-$server"

    /** Photos picked by hand wait in their own line, so another run cannot drop them. */
    private fun chosenName(server: String) = "server-backup-chosen-$server"

    /** Idempotent: enqueues, updates or cancels the periodic work to match [schedule]. */
    fun apply(context: Context, server: String, schedule: BackupSchedule) {
        val manager = WorkManager.getInstance(context)
        val plan = schedule.toPeriodicPlan()
        if (plan == null) {
            manager.cancelUniqueWork(periodicName(server))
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
            periodicName(server),
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<GalleryScheduledBackupWorker>(
                    plan.periodMinutes,
                    TimeUnit.MINUTES,
                    plan.flexMinutes,
                    TimeUnit.MINUTES,
                )
                .setConstraints(constraints)
                .setInputData(workDataOf(ServerKey to server))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, plan.backoffInitialSeconds, TimeUnit.SECONDS)
                .build(),
        )
    }

    /** When WorkManager will next start the periodic work; null when none is enqueued. */
    fun nextRunAt(context: Context, server: String): Flow<Long?> =
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(periodicName(server))
            .map { infos -> nextRunAtOf(infos) }
            .distinctUntilChanged()

    /**
     * One run now, whatever the schedule says; only a network is required, [unmetered] when it was not
     * asked for by hand. [photos] limits it to those MediaStore ids.
     */
    fun backUpNow(context: Context, server: String, photos: Set<Long>? = null, unmetered: Boolean = false) {
        val chosen = photos?.let { ids ->
            UUID.randomUUID().toString().also { ScheduledBackupStores.chosen(context, it).writeText(ids.joinToString("\n")) }
        }
        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                if (chosen == null) nowName(server) else chosenName(server),
                when {
                    chosen != null -> ExistingWorkPolicy.APPEND_OR_REPLACE
                    GalleryScheduledBackupWorker.isRunning(server) -> ExistingWorkPolicy.KEEP
                    // One that waits for Wi-Fi or for its next attempt gives way to this one.
                    else -> ExistingWorkPolicy.REPLACE
                },
                OneTimeWorkRequestBuilder<GalleryScheduledBackupWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(if (unmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
                            .build()
                    )
                    .setInputData(workDataOf(ServerKey to server, ChosenKey to chosen))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build(),
            )
    }

    /** The network that a run needs while it was asked for and has not begun, null when none waits. */
    fun waiting(context: Context, server: String): Flow<NetworkType?> {
        val manager = WorkManager.getInstance(context.applicationContext)
        return combine(
                manager.getWorkInfosForUniqueWorkFlow(nowName(server)),
                manager.getWorkInfosForUniqueWorkFlow(chosenName(server)),
            ) { now, chosen ->
                // After an attempt that failed, the status already says what happened.
                (now + chosen)
                    .firstOrNull { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 0 }
                    ?.constraints
                    ?.requiredNetworkType
            }
            .distinctUntilChanged()
    }

    /** Stops the run under way, or the one that waits to begin; the schedule stays. */
    fun stop(context: Context, server: String, pause: Boolean = false) {
        if (GalleryScheduledBackupWorker.isRunning(server)) return GalleryScheduledBackupWorker.cancelRunning(server, pause)
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(nowName(server))
        manager.cancelUniqueWork(chosenName(server))
    }

    /** Ends everything about a server that is being removed from the phone. */
    fun remove(context: Context, server: String) {
        GalleryScheduledBackupWorker.cancelRunning(server)
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(periodicName(server))
        manager.cancelUniqueWork(nowName(server))
        manager.cancelUniqueWork(chosenName(server))
        ScheduledBackupStores.of(context).forget(server)
    }

    /** Re-applies the saved schedules at app start. */
    fun install(context: Context) {
        if (Application.getProcessName() != context.packageName) return
        thread(name = "server-backup-install") {
            WorkManager.getInstance(context).cancelUniqueWork(SingleName)
            val stores = ScheduledBackupStores.of(context)
            runCatching { RemoteBackupProfiles.read(context) }.getOrDefault(emptyList()).forEach {
                val schedule = stores.schedule(it.id).schedule.value
                if (schedule.isPeriodic) apply(context, it.id, schedule)
                // The process died in the middle of a run.
                if (!GalleryScheduledBackupWorker.isRunning(it.id))
                    stores.status(it.id).update { status ->
                        if (status.state != BackupRunState.Running) status
                        else
                            status.copy(
                                state = BackupRunState.Interrupted,
                                pending = (status.progressTotal - status.progressDone).coerceAtLeast(0),
                                currentName = null,
                            )
                    }
            }
        }
    }
}

/** The earliest valid next schedule time of the enqueued or running periodic work, if any. */
internal fun nextRunAtOf(infos: List<WorkInfo>): Long? =
    infos
        .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        .map { it.nextScheduleTimeMillis }
        .filter { it != Long.MAX_VALUE }
        .minOrNull()
