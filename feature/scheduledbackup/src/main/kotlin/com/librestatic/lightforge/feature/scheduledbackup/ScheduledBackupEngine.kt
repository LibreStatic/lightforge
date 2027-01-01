package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteConnection
import com.librestatic.lightforge.core.remotestorage.RemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.RemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.RemoteDigest
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** [locationStripped] is true when the bytes come from the redacted copy, without GPS. */
class OpenedBackupMedia(val stream: InputStream, val locationStripped: Boolean = false)

interface BackupMediaSource {
    suspend fun candidates(): List<BackupCandidate>

    /** Original bytes, untouched when the location permission allows it. */
    fun open(candidate: BackupCandidate): OpenedBackupMedia
}

sealed interface EngineOutcome {
    data class Success(val copied: Int, val failed: Int, val bytes: Long) : EngineOutcome

    /** Transient and resumable: the ledger keeps what was uploaded. */
    data object Retry : EngineOutcome

    /** Attempt cap reached for this window; the ledger is kept for the next one. */
    data object GiveUp : EngineOutcome

    data class NeedsAttention(val reason: BackupAttentionReason) : EngineOutcome

    data class Cancelled(val copied: Int) : EngineOutcome
}

class ScheduledBackupEngine(
    private val connections: RemoteConnectionFactory,
    private val credentials: RemoteCredentialVault,
    private val profiles: () -> List<RemoteProfile>,
    private val source: BackupMediaSource,
    private val ledgers: UploadLedgerStore,
    private val status: BackupStatusStore,
    private val networkAllowed: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val locationGranted: () -> Boolean = { false },
    private val history: BackupHistoryStore? = null,
    private val unfinished: UnfinishedUploads? = null,
    private val remover: UnfinishedUploadsRemover? = null,
    private val settings: ServerSettingsUpload? = null,
) {
    @Volatile private var cancelRequested = false
    @Volatile private var pauseRequested = false
    @Volatile private var cancellation: RemoteCancellation? = null

    fun cancel() {
        cancelRequested = true
        cancellation?.cancel()
    }

    /** Stops like [cancel] but leaves the run marked as paused, to be continued. */
    fun pause() {
        pauseRequested = true
        cancel()
    }

    private class Abort(val outcome: EngineOutcome) : Exception()

    /** [chosen] limits the run to those photos, whatever the schedule copies. */
    suspend fun run(
        schedule: BackupSchedule,
        runAttemptCount: Int,
        chosen: Set<Long>? = null,
        onProgress: (done: Int, total: Int, currentName: String?) -> Unit = { _, _, _ -> },
    ): EngineOutcome {
        val outcome = copy(schedule, runAttemptCount, chosen, onProgress)
        record(outcome)
        // The others end with a server that does not answer or refuses this phone: the next run cleans up.
        if (outcome is EngineOutcome.Success || outcome is EngineOutcome.Cancelled) cleanUp(schedule)
        return outcome
    }

    /** Takes away what this run or an earlier one, cut short, left half written on the server. */
    private suspend fun cleanUp(schedule: BackupSchedule) {
        val names = unfinished?.names.orEmpty()
        if (names.isEmpty() || remover == null || !networkAllowed()) return
        val profile = profiles().firstOrNull { it.id == schedule.profileId } ?: return
        try {
            unfinished?.remove(remover.remove(profile, names))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Still noted: the next run tries again.
        }
    }

    private fun record(outcome: EngineOutcome) {
        val now = status.status.value
        val left = (now.progressTotal - now.itemsCopied).coerceAtLeast(0)
        val run =
            when (outcome) {
                is EngineOutcome.Success ->
                    // A run that found nothing new is not worth a line of its own.
                    if (outcome.copied == 0 && outcome.failed == 0) return
                    else
                        BackupRun(
                            clock(),
                            if (outcome.failed == 0) BackupRunEnd.Completed else BackupRunEnd.Partial,
                            outcome.copied,
                            outcome.failed,
                        )
                // It goes on by itself in a moment.
                EngineOutcome.Retry -> return
                EngineOutcome.GiveUp -> BackupRun(clock(), BackupRunEnd.Failed, now.itemsCopied, left)
                is EngineOutcome.NeedsAttention ->
                    BackupRun(clock(), BackupRunEnd.NeedsAttention, now.itemsCopied, left, outcome.reason)
                is EngineOutcome.Cancelled ->
                    BackupRun(
                        clock(),
                        if (pauseRequested) BackupRunEnd.Paused else BackupRunEnd.Cancelled,
                        outcome.copied,
                        left,
                    )
            }
        history?.add(run)
    }

    private suspend fun copy(
        schedule: BackupSchedule,
        runAttemptCount: Int,
        chosen: Set<Long>?,
        onProgress: (done: Int, total: Int, currentName: String?) -> Unit,
    ): EngineOutcome {
        cancelRequested = false
        pauseRequested = false
        // The counts of the previous run must not be taken for this one if it stops before copying.
        status.update { it.copy(itemsCopied = 0, itemsFailed = 0, progressDone = 0, progressTotal = 0, startedAt = null, currentName = null) }
        val profile = profiles().firstOrNull { it.id == schedule.profileId }
            ?: return attention(BackupAttentionReason.Unsupported)
        if (!networkAllowed()) return attention(BackupAttentionReason.Permission)
        val creds = credentials.load(profile.id) ?: return attention(BackupAttentionReason.Credentials)
        val token = RemoteCancellation()
        cancellation = token
        if (cancelRequested) token.cancel()
        var copied = 0
        var failed = 0
        var bytes = 0L
        var finished = false
        // Connecting can take a while: the screen says that it began.
        status.update { it.copy(state = BackupRunState.Running, attention = null) }
        try {
            val connection =
                try {
                    creds.use { connections.connect(profile, it, token) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is RemoteStorageException) unfinished?.add(e.residualNames)
                    return fail(e, runAttemptCount, token)
                }
            connection.use { conn ->
                unfinished?.add(conn.residualNames)
                conn.publishingProblem?.let {
                    return attention(
                        if (it == RemoteFailure.PERMISSION) BackupAttentionReason.Refused
                        else BackupAttentionReason.Unsupported
                    )
                }
                val ledger0 = ledgers.load(profile.id)
                var ledger = ledger0
                val todo =
                    select(
                        source.candidates().filter { chosen == null || it.mediaStoreId in chosen },
                        if (chosen == null) schedule.scope else BackupScope(BackupScopeKind.All),
                        ledger,
                        status.status.value.lastSuccessAt,
                        locationGranted(),
                    )
                val total = todo.size
                status.update {
                    it.copy(
                        state = BackupRunState.Running,
                        attention = null,
                        itemsCopied = 0,
                        itemsFailed = 0,
                        bytesCopied = 0,
                        progressDone = 0,
                        progressTotal = total,
                        startedAt = clock(),
                    )
                }
                try {
                    for ((index, c) in todo.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        token.check()
                        val previous = ledger[c.ledgerKey()]
                        val withLocation = previous != null && previous.locationStripped
                        val name = remoteName(c, withLocation)
                        onProgress(index, total, name)
                        status.update { it.copy(currentName = c.displayName) }
                        try {
                            val result = uploadOne(conn, c, name, token, withLocation)
                            if (result.bytes >= 0) {
                                copied++
                                bytes += result.bytes
                            }
                            ledger =
                                ledger.plus(
                                    c.ledgerKey(),
                                    if (result.keepPrevious && previous != null) {
                                        previous
                                    } else {
                                        LedgerEntry(
                                            name,
                                            c.sizeBytes.coerceAtLeast(0),
                                            clock(),
                                            result.locationStripped,
                                        )
                                    },
                                )
                            ledgers.save(profile.id, ledger)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: SourceUnavailable) {
                            failed++
                        } catch (e: Exception) {
                            if (e is RemoteStorageException &&
                                (e.failure == RemoteFailure.CANCELLED) && cancelRequested
                            ) {
                                throw e
                            }
                            when (val kind = classifyFailure(e)) {
                                is FailureKind.NeedsAttention ->
                                    throw Abort(EngineOutcome.NeedsAttention(kind.reason))
                                FailureKind.Transient ->
                                    if (e is RemoteStorageException &&
                                        (e.failure == RemoteFailure.CONNECTION ||
                                            e.failure == RemoteFailure.CANCELLED)
                                    ) {
                                        throw Abort(EngineOutcome.Retry)
                                    } else {
                                        failed++
                                    }
                            }
                        }
                        status.update {
                            it.copy(
                                itemsCopied = copied,
                                itemsFailed = failed,
                                bytesCopied = bytes,
                                progressDone = copied + failed,
                            )
                        }
                    }
                } catch (e: Abort) {
                    return finishAborted(e.outcome, runAttemptCount, copied, failed, bytes)
                } catch (e: RemoteStorageException) {
                    if (cancelRequested) return cancelled(copied, failed, bytes)
                    throw e
                }
                sendSettings(conn)
                val now = clock()
                status.update {
                    it.copy(
                        state = BackupRunState.Idle,
                        attention = null,
                        lastSuccessAt = now,
                        lastRunAt = now,
                        itemsCopied = copied,
                        itemsFailed = failed,
                        bytesCopied = bytes,
                        pending = failed,
                        progressDone = total,
                        progressTotal = total,
                        currentName = null,
                    )
                }
                finished = true
                return EngineOutcome.Success(copied, failed, bytes)
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            cancellation = null
            if (!finished && status.status.value.state == BackupRunState.Running) {
                // Cancelled or crashed mid-run: restore a non-running state with the partial counts. Never one that
                // reads as finished.
                status.update {
                    it.copy(
                        state =
                            when {
                                pauseRequested -> BackupRunState.Paused
                                cancelRequested -> BackupRunState.Stopped
                                else -> BackupRunState.Failed
                            },
                        pending = (it.progressTotal - it.itemsCopied).coerceAtLeast(0),
                        lastRunAt = clock(),
                        currentName = null,
                    )
                }
            }
        }
    }

    /** The photos are there whatever happens to this; the next run tries it again. */
    private suspend fun sendSettings(connection: RemoteConnection) {
        try {
            settings?.send(connection, unfinished)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun cancelled(copied: Int, failed: Int, bytes: Long): EngineOutcome {
        status.update {
            it.copy(
                state = if (pauseRequested) BackupRunState.Paused else BackupRunState.Stopped,
                pending = (it.progressTotal - copied).coerceAtLeast(0),
                currentName = null,
                lastRunAt = clock(),
                itemsCopied = copied,
                itemsFailed = failed,
                bytesCopied = bytes,
            )
        }
        return EngineOutcome.Cancelled(copied)
    }

    private fun finishAborted(
        outcome: EngineOutcome,
        runAttemptCount: Int,
        copied: Int,
        failed: Int,
        bytes: Long,
    ): EngineOutcome {
        if (cancelRequested) return cancelled(copied, failed, bytes)
        val final =
            if (outcome === EngineOutcome.Retry &&
                retryDecision(runAttemptCount, FailureKind.Transient) ==
                RetryDecision.GiveUpUntilNextWindow
            ) {
                EngineOutcome.GiveUp
            } else {
                outcome
            }
        status.update {
            val base =
                it.copy(
                    lastRunAt = clock(),
                    currentName = null,
                    itemsCopied = copied,
                    itemsFailed = failed,
                    bytesCopied = bytes,
                )
            if (final is EngineOutcome.NeedsAttention) {
                base.copy(state = BackupRunState.NeedsAttention, attention = final.reason)
            } else {
                base.copy(state = BackupRunState.Failed, attention = null)
            }
        }
        return final
    }

    private fun fail(e: Exception, runAttemptCount: Int, token: RemoteCancellation): EngineOutcome {
        if (cancelRequested) return cancelled(0, 0, 0)
        val outcome =
            when (val kind = classifyFailure(e)) {
                is FailureKind.NeedsAttention -> EngineOutcome.NeedsAttention(kind.reason)
                FailureKind.Transient ->
                    // Nothing was sent yet, so the place that is wrong is the folder itself.
                    if (e is RemoteStorageException && e.failure == RemoteFailure.INVALID_PATH)
                        EngineOutcome.NeedsAttention(BackupAttentionReason.Folder)
                    else EngineOutcome.Retry
            }
        return finishAborted(outcome, runAttemptCount, 0, 0, 0)
    }

    private fun attention(reason: BackupAttentionReason): EngineOutcome {
        status.update {
            it.copy(state = BackupRunState.NeedsAttention, attention = reason, lastRunAt = clock())
        }
        return EngineOutcome.NeedsAttention(reason)
    }

    private class SourceUnavailable : Exception()

    /**
     * [bytes] is the count copied, or -1 when nothing was sent. [keepPrevious] leaves the existing
     * ledger entry alone: a re-upload for the location found the source still stripped.
     */
    private class UploadResult(
        val bytes: Long,
        val locationStripped: Boolean = false,
        val keepPrevious: Boolean = false,
    )

    private suspend fun uploadOne(
        conn: RemoteConnection,
        c: BackupCandidate,
        name: String,
        token: RemoteCancellation,
        withLocation: Boolean,
    ): UploadResult {
        val existing = conn.stat(name)
        if (existing != null && existing.regularFile && c.sizeBytes > 0 && existing.size == c.sizeBytes) {
            return UploadResult(-1)
        }
        val opened =
            try {
                source.open(c)
            } catch (e: FileNotFoundException) {
                throw SourceUnavailable()
            } catch (e: SecurityException) {
                throw SourceUnavailable()
            }
        if (withLocation && opened.locationStripped) {
            // Still no location: a second stripped copy under another name would add nothing.
            opened.stream.close()
            return UploadResult(-1, locationStripped = true, keepPrevious = true)
        }
        val input = opened.stream
        val staging = ".lightforge-bk-${UUID.randomUUID()}.partial"
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        unfinished?.add(listOf(staging))
        input.use { ins ->
            conn.createExclusive(staging).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    token.check()
                    val n = ins.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                    count += n
                }
                out.flush()
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        conn.publishNoReplace(staging, name, RemoteDigest(count, hex))
        unfinished?.remove(listOf(staging))
        return UploadResult(count, opened.locationStripped)
    }
}
