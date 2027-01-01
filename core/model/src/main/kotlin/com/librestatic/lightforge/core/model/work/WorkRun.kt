package com.librestatic.lightforge.core.model.work

import java.io.File

/** How the process that was running a job ended, as the system remembers it. */
enum class ProcessEnd {
    /** Closed, swiped away, stopped, updated, or killed in the background: nothing the job did wrong. */
    Ordinary,
    /** The app crashed or stopped responding. */
    Crashed,
    /** The system ended the app for lack of memory while the person was using it. */
    OutOfMemory,
}

/** What to do with a job found unfinished. */
sealed interface WorkVerdict {
    data object GoOn : WorkVerdict
    data class Stop(val failure: WorkFailure) : WorkVerdict
}

/**
 * What is known about the runs of one job, written down before each run so the next launch can tell a job that brings
 * the app down from one that was merely interrupted.
 *
 * Only a crash counts, and only while the job makes no progress between crashes: a job that keeps advancing is never
 * given up on, no matter how often the app is closed.
 */
class WorkRun(directory: File) {
    private val notes = DurableProperties(File(directory.apply { mkdirs() }, "run"))

    /** Set when the job ended for a real reason and waits for the person to retry or discard it. */
    val stopped: WorkFailure? get() = notes["stopped"]?.let { name -> WorkFailure.entries.firstOrNull { it.name == name } }
    val missingBytes: Long? get() = notes["missing"]?.toLongOrNull()

    /** What to tell the person when the reason alone does not say enough. */
    val message: String? get() = notes["message"]

    /** The process that was running the job when it was last heard of, and since when; null when no run is open. */
    val openRun: Pair<Int, Long>?
        get() {
            val pid = notes["pid"]?.toIntOrNull() ?: return null
            return pid to (notes["since"]?.toLongOrNull() ?: 0L)
        }

    fun begin(pid: Int, nowMillis: Long) = notes.update {
        put("pid", pid.toString())
        put("since", nowMillis.toString())
        put("stopped", null)
        put("missing", null)
        put("message", null)
    }

    /** The run ended while the app was alive, whatever the outcome. */
    fun end() = notes.update { put("pid", null); put("since", null) }

    fun stop(failure: WorkFailure, missingBytes: Long? = null, message: String? = null) = notes.update {
        put("pid", null)
        put("since", null)
        put("stopped", failure.name)
        put("missing", missingBytes?.toString())
        put("message", message)
    }

    /** The person asked for another try, which starts with a clean slate. */
    fun retry() = notes.update {
        listOf("pid", "since", "stopped", "missing", "message", "crashes", "crashProgress").forEach { put(it, null) }
    }

    /**
     * Judges an open run left by a process that no longer exists. [progress] is what the job has achieved so far, see
     * [PartialWork.progress].
     */
    fun judge(end: ProcessEnd, progress: Long): WorkVerdict {
        stopped?.let { return WorkVerdict.Stop(it) }
        if (openRun == null) return WorkVerdict.GoOn
        if (end == ProcessEnd.Ordinary) {
            end()
            return WorkVerdict.GoOn
        }
        val stuck = notes["crashProgress"]?.toLongOrNull() == progress
        val crashes = if (stuck) (notes["crashes"]?.toIntOrNull() ?: 0) + 1 else 1
        notes.update {
            put("crashes", crashes.toString())
            put("crashProgress", progress.toString())
        }
        if (crashes < MaxCrashesWithoutProgress) {
            end()
            return WorkVerdict.GoOn
        }
        val failure = if (end == ProcessEnd.OutOfMemory) WorkFailure.NoMemory else WorkFailure.KeepsCrashing
        stop(failure)
        return WorkVerdict.Stop(failure)
    }

    companion object {
        /** One crash can be a coincidence; a second one at the very same point is not worth a third launch. */
        const val MaxCrashesWithoutProgress = 2
    }
}
