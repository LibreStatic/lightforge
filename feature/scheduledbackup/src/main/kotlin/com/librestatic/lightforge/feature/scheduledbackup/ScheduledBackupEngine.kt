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
) {
    @Volatile private var cancelRequested = false
    @Volatile private var cancellation: RemoteCancellation? = null

    fun cancel() {
        cancelRequested = true
        cancellation?.cancel()
    }

    private class Abort(val outcome: EngineOutcome) : Exception()

    suspend fun run(
        schedule: BackupSchedule,
        runAttemptCount: Int,
        onProgress: (done: Int, total: Int, currentName: String?) -> Unit = { _, _, _ -> },
    ): EngineOutcome {
        cancelRequested = false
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
        try {
            val connection =
                try {
                    creds.use { connections.connect(profile, it, token) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return fail(e, runAttemptCount, token)
                }
            connection.use { conn ->
                if (!conn.capabilities.atomicPublish) {
                    return attention(BackupAttentionReason.Unsupported)
                }
                val ledger0 = ledgers.load(profile.id)
                var ledger = ledger0
                val todo =
                    select(
                        source.candidates(),
                        schedule.scope,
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
                // Cancelled or crashed mid-run: restore a non-running state with the partial counts.
                status.update { it.copy(state = BackupRunState.Idle, lastRunAt = clock()) }
            }
        }
    }

    private fun cancelled(copied: Int, failed: Int, bytes: Long): EngineOutcome {
        status.update {
            it.copy(
                state = BackupRunState.Idle,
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
                FailureKind.Transient -> EngineOutcome.Retry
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
        return UploadResult(count, opened.locationStripped)
    }
}
