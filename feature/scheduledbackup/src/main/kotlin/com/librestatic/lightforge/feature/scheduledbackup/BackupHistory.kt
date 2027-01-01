package com.librestatic.lightforge.feature.scheduledbackup

import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BackupRunEnd {
    Completed,
    /** Finished, but some files could not be copied. */
    Partial,
    NeedsAttention,
    Failed,
    Paused,
    Cancelled,
    Interrupted,
}

/** One finished run, as the history shows it. */
data class BackupRun(
    val endedAt: Long,
    val end: BackupRunEnd,
    val copied: Int,
    val left: Int = 0,
    val attention: BackupAttentionReason? = null,
)

/** The latest runs of one server, newest first. Lines that cannot be read are skipped. */
class BackupHistoryStore(private val file: File) {
    private val flow = MutableStateFlow(read())
    val runs: StateFlow<List<BackupRun>> = flow.asStateFlow()

    @Synchronized
    fun add(run: BackupRun) {
        val next = (listOf(run) + flow.value).take(MaxRuns)
        flow.value = next
        try {
            atomicWrite(file, serializeRuns(next))
        } catch (_: IOException) {
            // Kept in memory; the next run writes the whole list again.
        }
    }

    private fun read(): List<BackupRun> =
        try {
            if (file.isFile) parseRuns(file.readText()) else emptyList()
        } catch (_: IOException) {
            emptyList()
        }

    private companion object {
        const val MaxRuns = 100
    }
}

private const val HISTORY_HEADER = "lf-history-v1"

internal fun serializeRuns(runs: List<BackupRun>): String = buildString {
    append(HISTORY_HEADER).append('\n')
    runs.forEach {
        append(it.endedAt).append('\t').append(it.end.name).append('\t')
        append(it.copied).append('\t').append(it.left).append('\t')
        append(it.attention?.name.orEmpty()).append('\n')
    }
}

internal fun parseRuns(text: String): List<BackupRun> {
    val lines = text.lines()
    if (lines.firstOrNull() != HISTORY_HEADER) return emptyList()
    return lines.drop(1).mapNotNull { line ->
        runCatching {
                val parts = line.split('\t')
                BackupRun(
                    endedAt = parts[0].toLong(),
                    end = BackupRunEnd.valueOf(parts[1]),
                    copied = parts[2].toInt(),
                    left = parts[3].toInt(),
                    attention = parts[4].ifEmpty { null }?.let(BackupAttentionReason::valueOf),
                )
            }
            .getOrNull()
    }
}
