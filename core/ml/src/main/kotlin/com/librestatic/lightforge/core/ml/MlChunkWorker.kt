package com.librestatic.lightforge.core.ml

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Duration

class MlChunkWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val task = inputData.getString(Input.Task)?.let { runCatching { MlTaskType.valueOf(it) }.getOrNull() }
            ?: return Result.failure()
        val mode = inputData.getString(Input.Mode)?.let { runCatching { MlRunMode.valueOf(it) }.getOrNull() }
            ?: return Result.failure()
        val engine = MlRuntimeRegistry.engine(task) ?: return Result.retry()
        val policy = MlWorkPolicy.forMode(mode)
        val state = MlStateStore(applicationContext)
        val runner = MlChunkRunner(
            state,
            MlExecutionController(
                AndroidThermalStatusProvider(applicationContext),
                AndroidFullAnalysisEligibility(applicationContext),
            ),
        )
        return when (val result = runner.run(engine, policy)) {
            is MlRunnerResult.Continue -> {
                setProgress(workDataOf(Output.Completed to result.checkpoint.completedItems))
                WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                    uniqueName(task),
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    request(task, mode, LocalAnalysisForegroundState.waitForNewWork(), delay = result.rest),
                )
                Result.success()
            }
            is MlRunnerResult.Finished -> {
                setProgress(workDataOf(Output.Completed to result.checkpoint.completedItems))
                chainNextStage(task, state)
                Result.success(workDataOf(Output.Completed to result.checkpoint.completedItems))
            }
            is MlRunnerResult.Backoff -> {
                // A fresh request restarts runAttemptCount, so waiting for power or a cooler
                // device never counts toward giving up.
                Log.i(LogTag, "Waiting on ${task.name}: ${result.wait.name}")
                WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                    uniqueName(task),
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    request(task, mode, result.wait),
                )
                Result.success()
            }
            is MlRunnerResult.Retry -> if (shouldGiveUp(runAttemptCount)) {
                // Belt and braces for a poison item no engine managed to suppress: succeed rather
                // than fail so the chained ML work is not cancelled. Clearing the requested mode
                // ends UI progress polling and lets enqueue()/resume() start a fresh series.
                Log.w(LogTag, "Giving up on ${task.name} after $runAttemptCount attempts: ${result.reason}")
                state.setRequestedMode(task, null)
                Result.success()
            } else {
                Log.w(LogTag, "Backing off ${task.name}: ${result.reason}")
                Result.retry()
            }
            MlRunnerResult.Stopped -> Result.success()
        }
    }

    /**
     * People analysis is three dependent stages. Chaining them here keeps grouping going when
     * the app is backgrounded or killed after an earlier stage finishes.
     */
    private fun chainNextStage(task: MlTaskType, state: MlStateStore) {
        val next = nextStage(task) ?: return
        if (!state.isConsentEnabled(next) || state.isPaused(next)) return
        MlScheduler(applicationContext).enqueue(next, MlRunMode.FullLibrary)
    }

    companion object {
        private const val LogTag = "LightforgeMl"

        /** The stage that consumes [task]'s output, or null when nothing depends on it. */
        internal fun nextStage(task: MlTaskType): MlTaskType? = when (task) {
            MlTaskType.FaceDetection -> MlTaskType.FaceEmbeddings
            MlTaskType.FaceEmbeddings -> MlTaskType.PersonClustering
            else -> null
        }
        internal fun uniqueName(task: MlTaskType) = "lightforge-ml-${task.name}"
        internal fun request(
            task: MlTaskType,
            mode: MlRunMode,
            wait: MlBackoffWait? = null,
            /** A cooling rest before the next chunk at [ThermalPace.Slow]. */
            delay: Duration? = null,
        ): OneTimeWorkRequest {
            val policy = MlWorkPolicy.forMode(mode)
            val request = OneTimeWorkRequestBuilder<MlChunkWorker>()
                .setInputData(input(task, mode))
                .setConstraints(
                    if (wait == MlBackoffWait.Charging) {
                        policy.constraints.requiringCharging()
                    } else {
                        policy.constraints
                    },
                )
                .addTag(uniqueName(task))
            (delay ?: ThermalHoldWait.takeIf { wait == MlBackoffWait.Thermal })?.let { request.setInitialDelay(it) }
            // Android's JobScheduler rejects backoff criteria for idle-mode jobs.
            // Keep this guard if a future background-only mode adds that constraint.
            if (!policy.constraints.requiresDeviceIdle()) {
                request.setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
            }
            return request.build()
        }

        internal fun input(task: MlTaskType, mode: MlRunMode): Data =
            workDataOf(Input.Task to task.name, Input.Mode to mode.name)
    }

    private object Input { const val Task = "task"; const val Mode = "mode" }
    private object Output { const val Completed = "completed" }
}

/**
 * A chunk that keeps failing is almost always a single undecodable item the engine could not
 * suppress. Stop after [MaxChunkRunAttempts] so one bad file cannot retry forever.
 */
internal fun shouldGiveUp(runAttemptCount: Int): Boolean = runAttemptCount >= MaxChunkRunAttempts

internal const val MaxChunkRunAttempts = 5

/** What a backed-off run waits for before it is tried again. */
enum class MlBackoffWait { Charging, Thermal }

/** Copies these constraints with charging required; the copying Builder constructor is library-restricted. */
fun Constraints.requiringCharging(): Constraints =
    Constraints.Builder()
        .setRequiredNetworkType(requiredNetworkType)
        .setRequiresBatteryNotLow(requiresBatteryNotLow())
        .setRequiresDeviceIdle(requiresDeviceIdle())
        .setRequiresStorageNotLow(requiresStorageNotLow())
        .setRequiresCharging(true)
        .build()
