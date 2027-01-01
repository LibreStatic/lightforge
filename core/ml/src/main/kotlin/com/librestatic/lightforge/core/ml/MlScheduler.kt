package com.librestatic.lightforge.core.ml

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import androidx.work.await
import java.time.Duration

data class MlControlState(
    val consentGranted: Boolean,
    val paused: Boolean,
    val completedItems: Long,
    val status: MlCheckpoint.Status?,
    val requested: Boolean = false,
    val runMode: MlRunMode? = null,
    val activeTask: MlTaskType? = null,
    /** Set while requested work waits on an external condition (power, heat) rather than the user. */
    val waitReason: MlBackoffWait? = null,
)

class MlScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)
    private val state = MlStateStore(appContext)

    fun setConsent(task: MlTaskType, enabled: Boolean) {
        state.setConsent(task, enabled)
        if (!enabled) {
            workManager.cancelUniqueWork(MlChunkWorker.uniqueName(task))
            state.setPaused(task, true)
            state.setRequestedMode(task, null)
        }
    }

    fun grantConsent(task: MlTaskType) = setConsent(task, true)

    suspend fun revokeConsentAndDelete(task: MlTaskType) = deleteDerivedData(task)

    fun enqueue(task: MlTaskType, mode: MlRunMode = MlRunMode.Recent): Boolean = enqueue(task, mode, delay = null)

    private fun enqueue(task: MlTaskType, mode: MlRunMode, delay: Duration?): Boolean {
        if (!state.isConsentEnabled(task)) return false
        if (state.requestedMode(task) != null) return true
        state.setPaused(task, false)
        state.setRequestedMode(task, mode)
        if (UserHardwareWorkloadGate.isActive()) return true
        workManager.enqueueUniqueWork(
            MlChunkWorker.uniqueName(task),
            ExistingWorkPolicy.KEEP,
            MlChunkWorker.request(task, mode, LocalAnalysisForegroundState.waitForNewWork(), delay),
        )
        return true
    }

    /**
     * Photos were added or changed: queue every consented, unpaused analysis again. A finished task
     * is otherwise never run again, so new photos went unanalyzed (no duplicates, text or labels).
     * Engines pick only items that are missing or out of date, so a pass with nothing new ends at
     * once. Face embeddings and person grouping follow face detection through the stage chain.
     *
     * Changes that arrive close together share one pass: it starts [NewPhotosDelay] after the first, and
     * a task already asked for is not asked for again. With the app closed the pass waits for a charger.
     */
    fun onLibraryChanged() {
        MlTaskType.entries.filter { it !in ChainedStages }.forEach { task ->
            if (!state.isConsentEnabled(task) || state.isPaused(task)) return@forEach
            enqueue(task, MlRunMode.Recent, NewPhotosDelay)
        }
    }

    /**
     * Photos whose labels must be made again (an update that reads them better) queue the label pass without waiting
     * for a change in the library. Does nothing once they are done, or while the person keeps that analysis off.
     */
    suspend fun resumeLabelRechecks(database: com.librestatic.lightforge.core.database.GalleryDatabase) {
        val task = MlTaskType.ImageLabels
        if (!state.isConsentEnabled(task) || state.isPaused(task) || state.requestedMode(task) != null) return
        if (database.libraryDao().hasLabelRechecks()) enqueue(task, MlRunMode.Recent)
    }

    fun pause(task: MlTaskType) {
        state.setPaused(task, true)
        state.setRequestedMode(task, null)
        workManager.cancelUniqueWork(MlChunkWorker.uniqueName(task))
    }

    fun unpause(task: MlTaskType) {
        state.setPaused(task, false)
    }

    fun resume(task: MlTaskType, mode: MlRunMode = MlRunMode.Recent): Boolean = enqueue(task, mode)

    suspend fun restart(task: MlTaskType, mode: MlRunMode): Boolean {
        if (!state.isConsentEnabled(task)) return false
        workManager.cancelUniqueWork(MlChunkWorker.uniqueName(task)).await()
        state.setRequestedMode(task, null)
        return enqueue(task, mode)
    }

    /**
     * Stops unplugged work while preserving its durable request: the replacement waits for a
     * charger, so plugging in resumes it from its checkpoint without reopening the app.
     */
    fun onAppBackgrounded() {
        LocalAnalysisForegroundState.setForeground(false)
        if (AndroidAnalysisBatteryStateProvider(appContext).current().charging) return
        resumeRequestedWork()
    }

    /** Replaces delayed retries so an eligible foreground pass resumes immediately. */
    fun onAppForegrounded() {
        LocalAnalysisForegroundState.setForeground(true)
        if (UserHardwareWorkloadGate.isActive()) return
        resumeRequestedWork()
    }

    /** Stops heavy analysis without changing consent, manual pause, checkpoints, or requested modes. */
    fun suspendForUserWork() {
        MlTaskType.entries.forEach { task ->
            state.checkpoint(task)?.takeIf { it.status == MlCheckpoint.Status.Running }?.let {
                state.write(it.copy(status = MlCheckpoint.Status.Ready))
            }
            workManager.cancelUniqueWork(MlChunkWorker.uniqueName(task))
        }
    }

    fun resumeAfterUserWork() {
        if (UserHardwareWorkloadGate.isActive()) return
        resumeRequestedWork()
    }

    private fun resumeRequestedWork() {
        MlTaskType.entries.forEach { task ->
            val mode = state.requestedMode(task) ?: return@forEach
            if (!state.isConsentEnabled(task) || state.isPaused(task)) return@forEach
            workManager.enqueueUniqueWork(
                MlChunkWorker.uniqueName(task),
                ExistingWorkPolicy.REPLACE,
                MlChunkWorker.request(task, mode, LocalAnalysisForegroundState.waitForNewWork()),
            )
        }
    }

    suspend fun deleteDerivedData(task: MlTaskType) {
        workManager.cancelUniqueWork(MlChunkWorker.uniqueName(task)).await()
        // It starts again by itself for what stays on.
        workManager.cancelUniqueWork(ServerPhotoAnalysisWorker.Name).await()
        MlRuntimeRegistry.engine(task)?.purgeDerivedData()
        state.clear(task)
        state.setConsent(task, false)
        state.setPaused(task, false)
    }

    fun checkpoint(task: MlTaskType): MlCheckpoint? = state.checkpoint(task)
    fun hasConsent(task: MlTaskType): Boolean = state.isConsentEnabled(task)

    fun controlState(task: MlTaskType): MlControlState {
        val checkpoint = state.checkpoint(task)
        return MlControlState(
            consentGranted = state.isConsentEnabled(task),
            paused = state.isPaused(task),
            completedItems = checkpoint?.completedItems ?: 0,
            status = checkpoint?.status,
            requested = state.requestedMode(task) != null,
            runMode = state.requestedMode(task),
            activeTask = task,
            waitReason = waitReason(task),
        )
    }

    private fun waitReason(task: MlTaskType): MlBackoffWait? {
        if (state.requestedMode(task) == null || state.checkpoint(task)?.status == MlCheckpoint.Status.Running) return null
        state.waitReason(task)?.let { return it }
        // WorkManager holds battery-not-low work before the worker can record why it is waiting.
        val battery = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return if (battery?.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false) == true) MlBackoffWait.Charging else null
    }

    private companion object {
        val NewPhotosDelay: Duration = Duration.ofSeconds(10)

        /** Started by [MlChunkWorker] when the stage before them finishes. */
        val ChainedStages = MlTaskType.entries.mapNotNull(MlChunkWorker::nextStage).toSet()
    }
}
