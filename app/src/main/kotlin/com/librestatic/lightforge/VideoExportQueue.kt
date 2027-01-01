package com.librestatic.lightforge

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.librestatic.lightforge.core.editing.video.VideoEditRecipe
import com.librestatic.lightforge.core.editing.video.VideoEditRecipeCodec
import com.librestatic.lightforge.core.editing.video.VideoExportPhase
import com.librestatic.lightforge.core.editing.video.videoExportDiagnostic
import com.librestatic.lightforge.core.ml.MlScheduler
import com.librestatic.lightforge.core.ml.UserHardwareWorkload
import com.librestatic.lightforge.core.ml.UserHardwareWorkloadGate
import com.librestatic.lightforge.feature.semanticsearch.SemanticAnalysisPriority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class VideoExportJobStatus { Queued, Running, Completed, Failed, Cancelled }

data class VideoExportJob(
    val id: String,
    val workId: String,
    val inputUri: String,
    val encodedRecipe: String,
    val displayName: String,
    val status: VideoExportJobStatus,
    val phase: VideoExportPhase,
    val progressPermille: Int,
    val outputUri: String? = null,
    val pendingUri: String? = null,
    val error: String? = null,
    val usedSoftwareCodec: Boolean = false,
    /** Media3 changed the requested encoder format or resolution to one the device supports. */
    val usedEncoderFallback: Boolean = false,
    val codecName: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** Being stopped is not a failure: the export waits for its next turn with what it has already done. */
internal fun VideoExportJob.afterWorkerInterruption(): VideoExportJob =
    if (status == VideoExportJobStatus.Cancelled) copy(error = null)
    else copy(status = VideoExportJobStatus.Queued, error = null)

/** Another try the person asked for. */
internal fun VideoExportJob.queuedAgain(workId: String): VideoExportJob = copy(
    workId = workId, status = VideoExportJobStatus.Queued, phase = VideoExportPhase.Preparing, progressPermille = 0, error = null,
)

/** What the system has noted for an export it still means to run. */
internal class QueuedVideoExport(val running: Boolean, val startsAtMillis: Long)

/**
 * The unfinished exports that have to be given to the system's queue again, oldest first: those nothing is going to
 * run any more, or all of them when the queue is only waiting. Every time the app is closed in the middle of an export
 * the system waits longer before it goes on (up to hours), which makes no sense with the app open. [queued] answers for
 * a work id, with null when the system will not run it.
 */
internal fun videoExportsToQueueAgain(
    jobs: List<VideoExportJob>,
    nowMillis: Long,
    queued: (String) -> QueuedVideoExport?,
): List<VideoExportJob> {
    val unfinished = jobs.filter { it.status == VideoExportJobStatus.Queued || it.status == VideoExportJobStatus.Running }
        .sortedBy(VideoExportJob::createdAtMillis)
    val known = unfinished.mapNotNull { queued(it.workId) }
    val onlyWaiting = known.none { it.running } &&
        known.any { it.startsAtMillis > nowMillis + SoonMillis && it.startsAtMillis != Long.MAX_VALUE }
    return if (onlyWaiting) unfinished else unfinished.filter { queued(it.workId) == null }
}

private const val SoonMillis = 1_000L

/** Durable file-backed export state; WorkManager owns execution and FIFO ordering. */
class VideoExportStore private constructor(private val context: Context) {
    private val directory = File(context.filesDir, "video-export-jobs").apply { mkdirs() }
    private val mutableJobs = MutableStateFlow(readAll())
    val jobs = mutableJobs.asStateFlow()

    fun enqueue(input: Uri, recipe: VideoEditRecipe): VideoExportJob =
        newVideoExportJob(input, recipe, VideoExportMaker.EditedName).let { job -> start(job) { it } }

    /** Gives a job that was being done elsewhere, with the parts it has, to the queue. */
    fun adopt(job: VideoExportJob) {
        if (get(job.id) == null) start(job) { it }
    }

    /** Lists an export that could not be made elsewhere, so that the person can try again. */
    fun addFailed(job: VideoExportJob, message: String) = write(job.copy(status = VideoExportJobStatus.Failed, error = message))

    /** Another try for an export that could not be made. */
    fun retry(id: String) {
        val job = get(id)?.takeIf { it.status == VideoExportJobStatus.Failed } ?: return
        start(job) { it.queuedAgain(it.workId) }
    }

    /**
     * Makes the unfinished exports go on now: puts back in the system's queue those that lost their place, for example
     * because the person force-closed the app, and does not wait for the time the system leaves after a closed app.
     */
    suspend fun reconcile() = withContext(Dispatchers.IO) {
        val manager = WorkManager.getInstance(context)
        val queued = jobs.value.associate { job ->
            job.workId to try {
                manager.getWorkInfoById(UUID.fromString(job.workId)).get()?.takeUnless { it.state.isFinished }
                    ?.let { QueuedVideoExport(it.state == WorkInfo.State.RUNNING, it.nextScheduleTimeMillis) }
            } catch (unknown: Exception) {
                Log.w(VideoExportWorker.Tag, "The state of a video export cannot be read", unknown)
                QueuedVideoExport(running = true, startsAtMillis = Long.MAX_VALUE)
            }
        }
        val again = videoExportsToQueueAgain(jobs.value, System.currentTimeMillis(), queued::get)
        val replaces = again.any { queued[it.workId] != null }
        again.forEachIndexed { index, job ->
            start(job, if (replaces && index == 0) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE) { it }
        }
    }

    @Synchronized
    private fun start(
        job: VideoExportJob,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE,
        change: (VideoExportJob) -> VideoExportJob,
    ): VideoExportJob {
        val request = OneTimeWorkRequestBuilder<VideoExportWorker>()
            .setInputData(workDataOf(VideoExportWorker.JobIdKey to job.id))
            .addTag(VideoExportWorker.ExportTag)
            // Only counts while the app stays closed after the system or the person closed it; see [reconcile].
            .setBackoffCriteria(BackoffPolicy.LINEAR, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
            .build()
        val started = change(job.copy(workId = request.id.toString())).copy(updatedAtMillis = System.currentTimeMillis())
        write(started)
        WorkManager.getInstance(context).beginUniqueWork(
            VideoExportWorker.QueueName,
            policy,
            request,
        ).enqueue()
        return started
    }

    fun cancel(job: VideoExportJob) {
        update(job.id) { it.copy(status = VideoExportJobStatus.Cancelled) }
    }

    @Synchronized
    fun get(id: String): VideoExportJob? = read(File(directory, "$id.json"))

    @Synchronized
    fun update(id: String, block: (VideoExportJob) -> VideoExportJob): VideoExportJob? {
        val current = get(id) ?: return null
        val updated = block(current).copy(updatedAtMillis = System.currentTimeMillis())
        write(updated)
        return updated
    }

    /** Drops the export without a trace, for one the person let go. */
    @Synchronized
    fun forget(id: String) {
        File(directory, "$id.json").delete()
        mutableJobs.value = readAll()
    }

    @Synchronized
    private fun write(job: VideoExportJob) {
        val destination = File(directory, "${job.id}.json")
        val temporary = File(directory, "${job.id}.tmp")
        temporary.outputStream().use { it.write(job.toJson().toString().toByteArray()); it.fd.sync() }
        check(temporary.renameTo(destination) || temporary.copyTo(destination, overwrite = true).let { temporary.delete(); true })
        mutableJobs.value = readAll()
    }

    private fun readAll(): List<VideoExportJob> = directory.listFiles { file -> file.extension == "json" }
        ?.mapNotNull(::read)
        ?.sortedByDescending(VideoExportJob::createdAtMillis)
        .orEmpty()

    private fun read(file: File): VideoExportJob? = runCatching { videoExportJob(file.readText()) }.getOrNull()

    companion object {
        @SuppressLint("StaticFieldLeak") // Holds only the process-lifetime application context.
        @Volatile private var instance: VideoExportStore? = null
        fun get(context: Context): VideoExportStore = instance ?: synchronized(this) {
            instance ?: VideoExportStore(context.applicationContext).also { instance = it }
        }
    }
}

/** A job that nothing runs yet. Its file name is decided here, once: every run adds the same file. */
internal fun newVideoExportJob(input: Uri, recipe: VideoEditRecipe, namePrefix: String): VideoExportJob {
    val now = System.currentTimeMillis()
    return VideoExportJob(
        id = UUID.randomUUID().toString(),
        workId = "",
        inputUri = input.toString(),
        encodedRecipe = VideoEditRecipeCodec.encode(recipe),
        displayName = "$namePrefix-$now.mp4",
        status = VideoExportJobStatus.Queued,
        phase = VideoExportPhase.Preparing,
        progressPermille = 0,
        createdAtMillis = now,
        updatedAtMillis = now,
    )
}

internal fun videoExportJob(text: String): VideoExportJob {
    val json = JSONObject(text)
    return VideoExportJob(
        id = json.getString("id"),
        workId = json.getString("workId"),
        inputUri = json.getString("inputUri"),
        encodedRecipe = json.getString("encodedRecipe"),
        displayName = json.getString("displayName"),
        status = VideoExportJobStatus.valueOf(json.getString("status")),
        phase = VideoExportPhase.valueOf(json.getString("phase")),
        progressPermille = json.getInt("progressPermille"),
        outputUri = json.optString("outputUri").takeIf(String::isNotBlank),
        pendingUri = json.optString("pendingUri").takeIf(String::isNotBlank),
        error = json.optString("error").takeIf(String::isNotBlank),
        usedSoftwareCodec = json.optBoolean("usedSoftwareCodec"),
        usedEncoderFallback = json.optBoolean("usedEncoderFallback"),
        codecName = json.optString("codecName").takeIf(String::isNotBlank),
        createdAtMillis = json.getLong("createdAtMillis"),
        updatedAtMillis = json.getLong("updatedAtMillis"),
    )
}

internal fun VideoExportJob.toJson() = JSONObject().apply {
    put("id", id); put("workId", workId); put("inputUri", inputUri)
    put("encodedRecipe", encodedRecipe); put("displayName", displayName)
    put("status", status.name); put("phase", phase.name); put("progressPermille", progressPermille)
    put("outputUri", outputUri ?: ""); put("pendingUri", pendingUri ?: ""); put("error", error ?: "")
    put("usedSoftwareCodec", usedSoftwareCodec); put("usedEncoderFallback", usedEncoderFallback)
    put("codecName", codecName ?: "")
    put("createdAtMillis", createdAtMillis); put("updatedAtMillis", updatedAtMillis)
}

class VideoExportWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val store = VideoExportStore.get(context)
    private val pendingWork = PendingWork.of(context)
    private val maker = VideoExportMaker(context.applicationContext, pendingWork)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private var lastNotifiedPermille = -1
    private var lastPersistedPermille = -1
    private var lastPersistedPhase: VideoExportPhase? = null

    override suspend fun doWork(): Result {
        val id = inputData.getString(JobIdKey) ?: return Result.success()
        val original = store.get(id) ?: return Result.success()
        if (original.status == VideoExportJobStatus.Completed && original.outputUri != null) return Result.success()
        if (original.status == VideoExportJobStatus.Cancelled) return cleanUpCancelled(original)
        // It waits for the person.
        if (original.status == VideoExportJobStatus.Failed) return Result.success()
        createChannel()
        // The system can refuse this for a while. The export then goes on without it for as long as it is let, and
        // from where it was when it gets its next turn.
        try {
            setForeground(foreground(original, original.progressPermille, original.phase))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(Tag, "Video export $id runs without the foreground", failure)
        }
        return supervisorScope {
            val export = async { pendingRun(id, original) }
            val cancellationMonitor = launch {
                while (export.isActive) {
                    delay(CancellationPollMillis)
                    if (store.get(id)?.status == VideoExportJobStatus.Cancelled) {
                        export.cancel(CancellationException("Video export cancelled by user"))
                    }
                }
            }
            try {
                export.await()
            } catch (cancelled: CancellationException) {
                if (store.get(id)?.status == VideoExportJobStatus.Cancelled) cleanUpCancelled(original)
                else throw cancelled
            } finally {
                cancellationMonitor.cancel()
            }
        }
    }

    private suspend fun cleanUpCancelled(job: VideoExportJob): Result = withContext(NonCancellable) {
        maker.deleteHidden(job)
        pendingWork.forget(PendingWorkKind.Video.key(job.id))
        Result.success()
    }

    private suspend fun pendingRun(id: String, original: VideoExportJob): Result {
        val key = PendingWorkKind.Video.key(id)
        return try {
            pendingWork.run(key) { runExport(id, original) }
        } catch (cancelled: CancellationException) {
            // Only the explicit store flag represents a user cancellation. WorkManager can also
            // stop a CoroutineWorker when constraints or system scheduling change; treating that
            // interruption as a completed user cancellation would permanently lose the export.
            store.update(id, VideoExportJob::afterWorkerInterruption)
            throw cancelled
        } catch (failure: Throwable) {
            maker.deleteHidden(original)
            val stopped = stoppedWork(key, PendingWorkKind.Video, failure)
            // Users see a localized sentence; Media3's error code and causes stay in the log.
            val message = workFailureText(applicationContext, stopped)
            Log.e(Tag, "Video export $id failed: ${videoExportDiagnostic(failure, message)}", failure)
            val failed = store.update(id) { it.copy(status = VideoExportJobStatus.Failed, error = message) }
            pendingWork.stop(stopped)
            if (failed != null) notifications.notify(notificationId(id), failureNotification(failed))
            // A failed item must not cancel later dependants in the FIFO WorkManager chain.
            Result.success(Data.Builder().putString("error", message).build())
        }
    }

    private suspend fun runExport(id: String, original: VideoExportJob): Result {
        val lease = UserHardwareWorkloadGate.acquire(UserHardwareWorkload.VideoExport)
        if (lease.activatedGate) {
            MlScheduler(applicationContext).suspendForUserWork()
            SemanticAnalysisPriority.suspendForUserWork(applicationContext)
        }
        try {
            // Earlier versions of the app started over every time and left this behind.
            original.pendingUri?.let { stale ->
                runCatching { applicationContext.contentResolver.delete(stale.toUri(), null, null) }
                store.update(id) { it.copy(pendingUri = null) }
            }
            // What was already reached stays on screen while the export finds its place again.
            val reached = original.progressPermille.coerceIn(10, 840)
            update(id, VideoExportJobStatus.Running, original.phase.takeIf { it < VideoExportPhase.Publishing } ?: VideoExportPhase.Preparing, reached)
            val renderBase = if (VideoEditRecipeCodec.decode(original.encodedRecipe).slowMotionSegments.isEmpty()) 100 else 350
            val made = maker.make(
                original,
                onProgress = { progress ->
                    val permille = when (progress.phase) {
                        VideoExportPhase.Preparing -> reached
                        VideoExportPhase.GeneratingFrames -> 50 + ((progress.fraction ?: 0f) * 300).toInt()
                        VideoExportPhase.Rendering -> renderBase +
                            ((progress.fraction ?: 0f) * (840 - renderBase)).toInt()
                        else -> 840
                    }
                    update(id, VideoExportJobStatus.Running, progress.phase, permille)
                },
                onRendered = { output ->
                    publicationObservers[original.inputUri]?.invoke(original, output)
                    requirePublicationAccess(id, original)
                    update(id, VideoExportJobStatus.Running, VideoExportPhase.Publishing, 850)
                },
                beforePublish = { requirePublicationAccess(id, original) },
                onPublishing = { copied, total ->
                    update(id, VideoExportJobStatus.Running, VideoExportPhase.Publishing, 850 + (copied * 100L / total).toInt())
                },
                onVerifying = { update(id, VideoExportJobStatus.Running, VideoExportPhase.Verifying, 970) },
            )
            val completed = store.update(id) {
                it.copy(
                    status = VideoExportJobStatus.Completed,
                    phase = VideoExportPhase.Completed,
                    progressPermille = 1000,
                    outputUri = made.uri,
                    pendingUri = null,
                    usedSoftwareCodec = made.result.usedSoftwareCodec,
                    usedEncoderFallback = made.result.fallbackWarning != null,
                    codecName = made.result.videoEncoderName ?: made.result.videoDecoderName,
                    error = null,
                )
            }
            pendingWork.forget(PendingWorkKind.Video.key(id))
            if (completed == null) return Result.success()
            notifications.notify(notificationId(id), completionNotification(completed))
            return Result.success(workDataOf(OutputUriKey to made.uri))
        } finally {
            UserHardwareWorkloadGate.release(lease)
            if (!UserHardwareWorkloadGate.isActive()) {
                MlScheduler(applicationContext).resumeAfterUserWork()
                SemanticAnalysisPriority.resumeAfterUserWork(applicationContext)
            }
        }
    }

    private suspend fun requirePublicationAccess(id: String, original: VideoExportJob) {
        currentCoroutineContext().ensureActive()
        if (store.get(id)?.status == VideoExportJobStatus.Cancelled) {
            throw CancellationException("Video export cancelled by user")
        }
        // Existing renderer descriptors may outlive a revoked READ grant. Opening afresh is
        // required both before inserting a destination and after its complete verification.
        applicationContext.contentResolver.openFileDescriptor(original.inputUri.toUri(), "r")?.use { }
            ?: throw java.io.FileNotFoundException()
        currentCoroutineContext().ensureActive()
        if (store.get(id)?.status == VideoExportJobStatus.Cancelled) {
            throw CancellationException("Video export cancelled by user")
        }
    }

    private fun update(id: String, status: VideoExportJobStatus, phase: VideoExportPhase, permille: Int) {
        val boundedPermille = permille.coerceIn(0, 1000)
        if (status == VideoExportJobStatus.Running && phase == lastPersistedPhase &&
            boundedPermille < lastPersistedPermille + 5
        ) return
        val job = store.update(id) {
            if (it.status == VideoExportJobStatus.Cancelled && status == VideoExportJobStatus.Running) it
            else it.copy(status = status, phase = phase, progressPermille = boundedPermille, error = null)
        } ?: return
        if (job.status == VideoExportJobStatus.Cancelled) return
        lastPersistedPermille = boundedPermille
        lastPersistedPhase = phase
        if (boundedPermille == 0 || boundedPermille >= lastNotifiedPermille + 10) {
            lastNotifiedPermille = boundedPermille
            notifications.notify(notificationId(id), progressNotification(job))
        }
    }

    @SuppressLint("InlinedApi")
    private fun foreground(job: VideoExportJob, permille: Int, phase: VideoExportPhase): ForegroundInfo {
        val current = job.copy(progressPermille = permille, phase = phase)
        val serviceType = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        return ForegroundInfo(notificationId(job.id), progressNotification(current), serviceType)
    }

    private fun progressNotification(job: VideoExportJob): Notification = base(job)
        .setContentText(applicationContext.getString(job.phase.stringResource()))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(1000, job.progressPermille, false)
        .addAction(0, applicationContext.getString(R.string.video_export_cancel), cancelIntent(job))
        .build()

    private fun cancelIntent(job: VideoExportJob): PendingIntent = PendingIntent.getBroadcast(
        applicationContext,
        notificationId(job.id),
        Intent(applicationContext, VideoExportCancelReceiver::class.java)
            .putExtra(JobIdKey, job.id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun completionNotification(job: VideoExportJob): Notification {
        val uri = requireNotNull(job.outputUri).toUri()
        val view = Intent(applicationContext, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(applicationContext, notificationId(job.id), view, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = when {
            job.usedSoftwareCodec -> R.string.video_export_complete_software
            job.usedEncoderFallback -> R.string.video_export_complete_fallback
            else -> R.string.video_export_complete
        }
        return base(job).setContentText(applicationContext.getString(text)).setContentIntent(pending).setAutoCancel(true)
            .addAction(0, applicationContext.getString(R.string.video_export_view), pending).build()
    }

    private fun failureNotification(job: VideoExportJob): Notification = base(job)
        .setContentText(job.error ?: applicationContext.getString(R.string.video_export_failed))
        .setAutoCancel(true).build()

    private fun base(job: VideoExportJob) = NotificationCompat.Builder(applicationContext, ChannelId)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(applicationContext.getString(R.string.video_export_title))
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)

    private fun createChannel() {
        notifications.createNotificationChannel(NotificationChannel(ChannelId, applicationContext.getString(R.string.video_export_channel), NotificationManager.IMPORTANCE_LOW))
    }

    private fun VideoExportPhase.stringResource() = when (this) {
        VideoExportPhase.Preparing -> R.string.video_export_preparing
        VideoExportPhase.GeneratingFrames -> R.string.video_export_generating_frames
        VideoExportPhase.Rendering -> R.string.video_export_rendering
        VideoExportPhase.Publishing -> R.string.video_export_publishing
        VideoExportPhase.Verifying -> R.string.video_export_verifying
        VideoExportPhase.Completed -> R.string.video_export_complete
    }

    private fun notificationId(id: String) = id.hashCode() and Int.MAX_VALUE

    companion object {
        private val publicationObservers = java.util.concurrent.ConcurrentHashMap<
            String, suspend (VideoExportJob, File) -> Unit,
        >()

        /** Observes a real rendered file; it does not replace rendering or publication results. */
        internal fun observeBeforePublication(
            inputUri: String,
            observer: suspend (VideoExportJob, File) -> Unit,
        ): AutoCloseable {
            require(inputUri.isNotBlank())
            check(publicationObservers.putIfAbsent(inputUri, observer) == null)
            return AutoCloseable { publicationObservers.remove(inputUri, observer) }
        }

        const val JobIdKey = "video-export-job-id"
        const val OutputUriKey = "video-export-output-uri"
        const val ExportTag = "video-export"
        const val QueueName = "video-export-fifo"
        internal const val Tag = "VideoExportWorker"
        private const val ChannelId = "video-export"
        private const val CancellationPollMillis = 250L
    }
}

class VideoExportCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra(VideoExportWorker.JobIdKey)?.let { id ->
            VideoExportStore.get(context).get(id)?.let(VideoExportStore.get(context)::cancel)
        }
    }
}
