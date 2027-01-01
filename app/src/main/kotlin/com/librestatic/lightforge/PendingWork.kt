package com.librestatic.lightforge

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import android.util.Log
import com.librestatic.lightforge.core.model.work.NotEnoughSpaceException
import com.librestatic.lightforge.core.model.work.PartialWork
import com.librestatic.lightforge.core.model.work.ProcessEnd
import com.librestatic.lightforge.core.model.work.WorkFailedException
import com.librestatic.lightforge.core.model.work.WorkFailure
import com.librestatic.lightforge.core.model.work.WorkRun
import com.librestatic.lightforge.core.model.work.WorkVerdict
import com.librestatic.lightforge.core.model.work.workFailureOf
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a long job makes. [prefix] starts the name of its directory. */
internal enum class PendingWorkKind(val prefix: String) {
    Photo("photo"),
    Video("video"),
    Gif("gif"),
    Collage("collage"),
    MemoryVideo("memory"),
    ;

    fun key(id: Any) = "$prefix-$id"
}

/** A job that ended for a real reason. It waits for the person to try again or let it go. */
internal data class StoppedWork(
    val key: String,
    val kind: PendingWorkKind,
    val failure: WorkFailure,
    val missingBytes: Long? = null,
    /** A sentence for this very case, when the general one for [failure] would say less. */
    val message: String? = null,
) {
    val id: String get() = key.substringAfter('-')
}

internal fun stoppedWork(key: String, kind: PendingWorkKind, failure: Throwable): StoppedWork {
    val causes = generateSequence(failure) { it.cause }.take(16).toList()
    val explained = causes.firstNotNullOfOrNull { it as? ExplainedFailure }
    val missing = causes.firstNotNullOfOrNull { it as? NotEnoughSpaceException }
    return StoppedWork(key, kind, explained?.failure ?: workFailureOf(failure), missing?.missingBytes, explained?.text)
}

/** A failure that already knows what to tell the person. */
internal class ExplainedFailure(val text: String, val failure: WorkFailure = WorkFailure.Unsupported, cause: Throwable? = null) :
    Exception(text, cause)

/**
 * Where long jobs keep what they have finished, so that the app can be closed at any moment and go on later.
 *
 * Every job has a directory of its own with the notes about its runs and its parts. Being closed or killed leaves it as
 * it is. It goes away when the job is done or the person lets it go; when it fails for a real reason the parts go, and
 * the notes stay to offer another try.
 */
internal class PendingWork(
    private val root: File,
    private val appVersion: Long,
    private val pid: Int,
    private val processEnd: (pid: Int, sinceMillis: Long) -> ProcessEnd,
    private val freeBytes: () -> Long,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val running = ConcurrentHashMap<String, Mutex>()
    private val mutableStopped = MutableStateFlow(readStopped())

    val stopped = mutableStopped.asStateFlow()

    private fun directory(key: String) = File(root, key)

    /** The finished parts of a job. Those of another [signature] or app version are not reused. */
    fun partial(key: String, signature: String): PartialWork =
        PartialWork.open(File(directory(key), PartsName), "$appVersion\n$signature")

    fun isStopped(key: String): Boolean = mutableStopped.value.any { it.key == key }

    /**
     * Runs one try of the job, never two at the same time. Throws right away when the app crashed again and again at
     * the point where the job is now. [progress] tells how far the job got when its parts are kept somewhere else.
     */
    suspend fun <T> run(
        key: String,
        progress: () -> Long = { PartialWork.progressIn(File(directory(key), PartsName)) },
        block: suspend () -> T,
    ): T = running.getOrPut(key) { Mutex() }.withLock {
        val notes = WorkRun(directory(key))
        val open = notes.openRun
        val end = if (open == null || open.first == pid) ProcessEnd.Ordinary else processEnd(open.first, open.second)
        val verdict = notes.judge(end, progress())
        if (verdict is WorkVerdict.Stop) throw WorkFailedException(verdict.failure, "The job was stopped before")
        notes.begin(pid, now())
        try {
            block()
        } finally {
            if (directory(key).isDirectory) notes.end()
        }
    }

    /** The job failed for a real reason: its parts go, and the person is told and asked. */
    fun stop(key: String, kind: PendingWorkKind, failure: Throwable) = stop(stoppedWork(key, kind, failure))

    fun stop(work: StoppedWork) {
        File(directory(work.key), PartsName).deleteRecursively()
        WorkRun(directory(work.key)).stop(work.failure, work.missingBytes, work.message)
        mutableStopped.value = mutableStopped.value.filterNot { it.key == work.key } + work
    }

    /** The person asked for another try. */
    fun retry(key: String) {
        WorkRun(directory(key)).retry()
        mutableStopped.value = mutableStopped.value.filterNot { it.key == key }
    }

    /** The job is done, or the person let it go. */
    fun forget(key: String) {
        directory(key).deleteRecursively()
        mutableStopped.value = mutableStopped.value.filterNot { it.key == key }
    }

    /** Removes what belongs to no job any more. [keys] are all the jobs of [kinds] that still exist. */
    fun sweep(kinds: Set<PendingWorkKind>, keys: Set<String>) {
        root.listFiles().orEmpty()
            .filter { file -> kinds.any { file.name.startsWith("${it.prefix}-") } && file.name !in keys }
            .filterNot { running[it.name]?.isLocked == true }
            .forEach { forget(it.name) }
    }

    /** Throws when [bytes] more do not fit, before any work is wasted on them. */
    fun ensureSpace(bytes: Long) {
        val missing = bytes + SpaceMargin - freeBytes()
        if (bytes > 0 && missing > 0) throw NotEnoughSpaceException(missing)
    }

    private fun readStopped(): List<StoppedWork> = root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { file ->
        val kind = PendingWorkKind.entries.firstOrNull { file.name.startsWith("${it.prefix}-") } ?: return@mapNotNull null
        val notes = WorkRun(file)
        notes.stopped?.let { StoppedWork(file.name, kind, it, notes.missingBytes, notes.message) }
    }

    companion object {
        private const val Tag = "LightforgePending"
        private const val PartsName = "parts"

        /** Left free for the rest of the phone. */
        private const val SpaceMargin = 32L * 1_024 * 1_024

        @Volatile private var instance: PendingWork? = null

        /** One for the whole process: the lock that keeps a job from running twice lives in it. */
        fun of(context: Context): PendingWork = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(context: Context) = PendingWork(
            root = File(context.noBackupFilesDir, "pending-work"),
            appVersion = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode,
            pid = android.os.Process.myPid(),
            processEnd = { pid, since -> processEndOf(context, pid, since) },
            freeBytes = { freeBytes(context) },
        )

        private fun processEndOf(context: Context, pid: Int, sinceMillis: Long): ProcessEnd = runCatching {
            val exit = context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, pid, 1)
                .firstOrNull { it.timestamp >= sinceMillis } ?: return ProcessEnd.Ordinary
            Log.i(Tag, "The process of an unfinished job ended with reason ${exit.reason}, importance ${exit.importance}")
            classifyProcessEnd(exit.reason, exit.importance)
        }.getOrDefault(ProcessEnd.Ordinary)

        /** What the system can still free for this app counts as free. */
        private fun freeBytes(context: Context): Long {
            val directory = context.noBackupFilesDir
            val now = directory.usableSpace
            return runCatching {
                val storage = context.getSystemService(StorageManager::class.java)
                maxOf(now, storage.getAllocatableBytes(storage.getUuidForPath(directory)))
            }.getOrDefault(now)
        }
    }
}

/** When this process began, on the clock of the files and of the library. */
internal fun processStartMillis(): Long =
    System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime() + android.os.Process.getStartElapsedRealtime()

private val ScratchPrefixes = listOf(
    PhotoSaveMaker.ScratchPrefix, "raw-scratch-save-", "video-export-", "instant-slow-", "creation-gif-", "creation-collage-",
    "rife-export-", com.librestatic.lightforge.core.editing.video.Media3VideoExporter.ScratchPrefix,
    com.librestatic.lightforge.core.editing.video.MemoryVideoExporter.ScratchPrefix,
)

/** Removes the scratch files that work of an earlier process left when it was cut short and that nobody goes on with. */
internal fun sweepScratch(cacheDirectory: File, before: Long) {
    cacheDirectory.listFiles().orEmpty()
        .filter { file -> ScratchPrefixes.any(file.name::startsWith) && file.lastModified() < before }
        .forEach { it.deleteRecursively() }
}

/** Only what the job itself can have caused counts against it. */
internal fun classifyProcessEnd(reason: Int, importance: Int): ProcessEnd = when (reason) {
    ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR -> ProcessEnd.Crashed
    // In the background any app can be the one that has to make room. In use, it was this one that took too much.
    ApplicationExitInfo.REASON_LOW_MEMORY ->
        if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) ProcessEnd.OutOfMemory else ProcessEnd.Ordinary
    else -> ProcessEnd.Ordinary
}

/** [failure], or what is wrong with the original when that is what lies behind it. */
internal fun withSourceProblem(context: Context, uri: Uri, failure: Throwable): Throwable {
    val known = generateSequence(failure) { it.cause }.take(16).any { it is ExplainedFailure } ||
        workFailureOf(failure) in setOf(WorkFailure.NoSpace, WorkFailure.NoMemory, WorkFailure.Unsupported)
    val problem = if (known) null else sourceProblem(context, uri)
    return if (problem == null) failure else WorkFailedException(problem, "The original cannot be opened", failure)
}

/** Why the original of a job cannot be opened now, or null when it can. */
internal fun sourceProblem(context: Context, uri: Uri): WorkFailure? = try {
    context.contentResolver.openFileDescriptor(uri, "r")?.use { }
    null
} catch (_: FileNotFoundException) {
    WorkFailure.SourceMissing
} catch (_: SecurityException) {
    WorkFailure.NoAccess
} catch (_: Exception) {
    null
}

/**
 * What tells one version of an original from another. Not the library's generation number, which also changes when the
 * person only marks a favorite.
 */
internal fun sourceSignature(context: Context, uri: Uri): String {
    val size = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull()
    val modified = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DATE_MODIFIED), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }
    }.getOrNull()
    return "$uri|$size|$modified"
}
