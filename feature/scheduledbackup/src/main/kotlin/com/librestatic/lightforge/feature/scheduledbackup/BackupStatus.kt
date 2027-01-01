package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class BackupRunState {
    Idle,
    Running,
    Failed,
    NeedsAttention,

    /** Stopped by the system (time limit, constraints); [BackupStatus.pending] items were left. */
    Interrupted,
    /** Stopped by the person, who can continue from where it was. */
    Paused,

    /** Cancelled by the person: [BackupStatus.pending] items of that run were left. */
    Stopped,
}

enum class BackupAttentionReason {
    Credentials,
    HostKey,
    Permission,
    Unsupported,
    Network,

    /** The folder of the copies is not on the server any more. */
    Folder,

    /** The server has no room left. */
    Full,

    /** The server does not let this user save in the folder. [Permission] is what this device does not allow. */
    Refused,
}

data class BackupStatus(
    val state: BackupRunState = BackupRunState.Idle,
    val lastSuccessAt: Long? = null,
    val lastRunAt: Long? = null,
    val itemsCopied: Int = 0,
    val itemsFailed: Int = 0,
    val pending: Int = 0,
    val bytesCopied: Long = 0,
    val nextRunAt: Long? = null,
    val attention: BackupAttentionReason? = null,
    val progressDone: Int = 0,
    val progressTotal: Int = 0,
    /** When the running backup began to copy; null while it is still connecting. */
    val startedAt: Long? = null,
    /** The photo being copied. Only while running, never written to disk. */
    val currentName: String? = null,
    /** A run was asked for and waits for the network. Comes from the system, never written to disk. */
    val waiting: Boolean = false,
    /** The run that waits was told to use Wi-Fi only, so mobile data does not start it. */
    val waitingForWifi: Boolean = false,
)

/** What may be said about the files of the phone after the last run. */
enum class CopyClaim {
    UpToDate,

    /** Some are not on the server, however the last run ended. */
    Missing,

    /** Not counted yet, so nothing is claimed. */
    Counting,
}

/** [missing] is how many files the server does not have right now, null while that is not known. */
fun BackupStatus.claim(missing: Int?): CopyClaim =
    when {
        itemsFailed > 0 || (missing ?: 0) > 0 -> CopyClaim.Missing
        missing == null -> CopyClaim.Counting
        else -> CopyClaim.UpToDate
    }

/** The status once the new identity of the server was accepted; null when it was not waiting for that. */
fun BackupStatus.afterAcceptedIdentity(): BackupStatus? =
    if (state == BackupRunState.NeedsAttention && attention == BackupAttentionReason.HostKey) {
        copy(state = BackupRunState.Idle, attention = null)
    } else {
        null
    }

interface BackupStatusStore {
    val status: StateFlow<BackupStatus>

    fun update(transform: (BackupStatus) -> BackupStatus)
}

class InMemoryBackupStatusStore(initial: BackupStatus = BackupStatus()) : BackupStatusStore {
    private val flow = MutableStateFlow(initial)
    override val status: StateFlow<BackupStatus> = flow.asStateFlow()

    override fun update(transform: (BackupStatus) -> BackupStatus) {
        flow.update(transform)
    }
}

/** Persists the status as a small versioned key=value file; unreadable files fall back to defaults. */
class FileBackupStatusStore(private val file: File) : BackupStatusStore {
    private val flow = MutableStateFlow(readStatus(file))
    override val status: StateFlow<BackupStatus> = flow.asStateFlow()

    @Synchronized
    override fun update(transform: (BackupStatus) -> BackupStatus) {
        val next = transform(flow.value)
        flow.value = next
        try {
            atomicWrite(file, serializeStatus(next))
        } catch (_: IOException) {
            // Keep the in-memory value; the next update retries the write.
        }
    }
}

/** File-backed schedule persistence with the same atomic write strategy. */
class BackupScheduleStore(private val file: File, private val initial: BackupSchedule = BackupSchedule()) {
    private val flow = MutableStateFlow(if (file.isFile) readSchedule(file) else initial)
    val schedule: StateFlow<BackupSchedule> = flow.asStateFlow()

    @Synchronized
    fun update(transform: (BackupSchedule) -> BackupSchedule) {
        val next = transform(flow.value)
        flow.value = next
        atomicWrite(file, serializeSchedule(next))
    }
}

private const val STATUS_HEADER = "lf-status-v1"
private const val SCHEDULE_HEADER = "lf-schedule-v1"

private fun parseKv(text: String, header: String): Map<String, String>? {
    val lines = text.lines().filter { it.isNotEmpty() }
    if (lines.firstOrNull() != header) return null
    return lines.drop(1).mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
    }.toMap()
}

internal fun serializeStatus(s: BackupStatus): String = buildString {
    append(STATUS_HEADER).append('\n')
    append("state=${s.state.name}\n")
    s.lastSuccessAt?.let { append("lastSuccessAt=$it\n") }
    s.lastRunAt?.let { append("lastRunAt=$it\n") }
    append("itemsCopied=${s.itemsCopied}\nitemsFailed=${s.itemsFailed}\n")
    append("pending=${s.pending}\nbytesCopied=${s.bytesCopied}\n")
    s.nextRunAt?.let { append("nextRunAt=$it\n") }
    s.attention?.let { append("attention=${it.name}\n") }
    append("progressDone=${s.progressDone}\nprogressTotal=${s.progressTotal}\n")
    s.startedAt?.let { append("startedAt=$it\n") }
}

internal fun parseStatus(text: String): BackupStatus {
    val m = try { parseKv(text, STATUS_HEADER) } catch (_: Exception) { null } ?: return BackupStatus()
    return try {
        BackupStatus(
            state = m["state"]?.let { BackupRunState.valueOf(it) } ?: BackupRunState.Idle,
            lastSuccessAt = m["lastSuccessAt"]?.toLong(),
            lastRunAt = m["lastRunAt"]?.toLong(),
            itemsCopied = m["itemsCopied"]?.toInt() ?: 0,
            itemsFailed = m["itemsFailed"]?.toInt() ?: 0,
            pending = m["pending"]?.toInt() ?: 0,
            bytesCopied = m["bytesCopied"]?.toLong() ?: 0,
            nextRunAt = m["nextRunAt"]?.toLong(),
            attention = m["attention"]?.let { BackupAttentionReason.valueOf(it) },
            progressDone = m["progressDone"]?.toInt() ?: 0,
            progressTotal = m["progressTotal"]?.toInt() ?: 0,
            startedAt = m["startedAt"]?.toLong(),
        )
    } catch (_: Exception) {
        BackupStatus()
    }
}

private fun readStatus(file: File): BackupStatus =
    try { if (file.isFile) parseStatus(file.readText()) else BackupStatus() } catch (_: IOException) { BackupStatus() }

internal fun serializeSchedule(s: BackupSchedule): String = buildString {
    append(SCHEDULE_HEADER).append('\n')
    append("enabled=${s.enabled}\nfrequency=${s.frequency.name}\n")
    s.profileId?.let { append("profileId=${enc(it)}\n") }
    append("scopeKind=${s.scope.kind.name}\n")
    append("albumIds=${s.scope.albumIds.sorted().joinToString(",")}\n")
    append("unmeteredOnly=${s.unmeteredOnly}\nchargingOnly=${s.chargingOnly}\n")
    append("batteryNotLow=${s.batteryNotLow}\n")
}

internal fun parseSchedule(text: String): BackupSchedule {
    val m = try { parseKv(text, SCHEDULE_HEADER) } catch (_: Exception) { null } ?: return BackupSchedule()
    return try {
        BackupSchedule(
            enabled = m["enabled"]?.toBooleanStrict() ?: false,
            frequency = m["frequency"]?.let { BackupFrequency.valueOf(it) } ?: BackupFrequency.Manual,
            profileId = m["profileId"]?.let { dec(it) },
            scope =
                BackupScope(
                    kind = m["scopeKind"]?.let { BackupScopeKind.valueOf(it) }
                        ?: BackupScopeKind.NewSinceLast,
                    albumIds =
                        m["albumIds"].orEmpty().split(',').filter { it.isNotEmpty() }
                            .map { it.toLong() }.toSet(),
                ),
            unmeteredOnly = m["unmeteredOnly"]?.toBooleanStrict() ?: true,
            chargingOnly = m["chargingOnly"]?.toBooleanStrict() ?: true,
            batteryNotLow = m["batteryNotLow"]?.toBooleanStrict() ?: true,
        )
    } catch (_: Exception) {
        BackupSchedule()
    }
}

private fun readSchedule(file: File): BackupSchedule =
    try { if (file.isFile) parseSchedule(file.readText()) else BackupSchedule() } catch (_: IOException) { BackupSchedule() }

sealed interface FailureKind {
    data object Transient : FailureKind

    data class NeedsAttention(val reason: BackupAttentionReason) : FailureKind
}

fun classifyFailure(error: Throwable): FailureKind =
    when (error) {
        is RemoteStorageException ->
            when (error.failure) {
                RemoteFailure.AUTHENTICATION ->
                    FailureKind.NeedsAttention(BackupAttentionReason.Credentials)
                RemoteFailure.IDENTITY_REQUIRED,
                RemoteFailure.IDENTITY_CHANGED ->
                    FailureKind.NeedsAttention(BackupAttentionReason.HostKey)
                RemoteFailure.PERMISSION ->
                    FailureKind.NeedsAttention(BackupAttentionReason.Refused)
                RemoteFailure.UNSUPPORTED ->
                    FailureKind.NeedsAttention(BackupAttentionReason.Unsupported)
                RemoteFailure.NOT_FOUND -> FailureKind.NeedsAttention(BackupAttentionReason.Folder)
                RemoteFailure.NO_SPACE -> FailureKind.NeedsAttention(BackupAttentionReason.Full)
                RemoteFailure.CONNECTION,
                RemoteFailure.CANCELLED,
                RemoteFailure.ALREADY_EXISTS,
                RemoteFailure.CONFLICT,
                RemoteFailure.INVALID_PATH -> FailureKind.Transient
            }
        is SecurityException -> FailureKind.NeedsAttention(BackupAttentionReason.Permission)
        else -> FailureKind.Transient
    }

enum class RetryDecision {
    Retry,
    GiveUpUntilNextWindow,
    StopNeedsAttention,
}

const val MAX_ATTEMPTS_PER_WINDOW = 5

/** [runAttemptCount] is WorkManager's zero-based count of earlier attempts. */
fun retryDecision(runAttemptCount: Int, kind: FailureKind): RetryDecision =
    when {
        kind is FailureKind.NeedsAttention -> RetryDecision.StopNeedsAttention
        runAttemptCount + 1 >= MAX_ATTEMPTS_PER_WINDOW -> RetryDecision.GiveUpUntilNextWindow
        else -> RetryDecision.Retry
    }
