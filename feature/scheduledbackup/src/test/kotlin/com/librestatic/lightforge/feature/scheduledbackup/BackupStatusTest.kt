package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupStatusTest {
    @get:Rule val tmp = TemporaryFolder()

    private val full = BackupStatus(
        BackupRunState.NeedsAttention, 1, 2, 3, 4, 5, 6, 7, BackupAttentionReason.HostKey, 8, 9)

    @Test
    fun in_memory_update() {
        val s = InMemoryBackupStatusStore()
        s.update { it.copy(state = BackupRunState.Running, itemsCopied = 2) }
        assertEquals(BackupRunState.Running, s.status.value.state)
        assertEquals(2, s.status.value.itemsCopied)
    }

    @Test
    fun file_status_round_trip_and_defaults() {
        val f = File(tmp.root, "d/status.txt")
        val a = FileBackupStatusStore(f)
        assertEquals(BackupStatus(), a.status.value)
        a.update { full }
        assertEquals(full, FileBackupStatusStore(f).status.value)
        a.update { BackupStatus() }
        assertEquals(BackupStatus(), FileBackupStatusStore(f).status.value)
        f.writeText("junk")
        assertEquals(BackupStatus(), FileBackupStatusStore(f).status.value)
        f.writeText("lf-status-v1\nstate=Bogus\n")
        assertEquals(BackupStatus(), FileBackupStatusStore(f).status.value)
    }

    @Test
    fun schedule_round_trip() {
        val f = File(tmp.root, "schedule.txt")
        val s = BackupSchedule(true, BackupFrequency.Weekly, "pro/file 1",
            BackupScope(BackupScopeKind.Albums, setOf(3, -4)), false, false, true)
        val store = BackupScheduleStore(f)
        assertEquals(BackupSchedule(), store.schedule.value)
        store.update { s }
        assertEquals(s, BackupScheduleStore(f).schedule.value)
        f.writeText("lf-schedule-v1\nfrequency=Nope\n")
        assertEquals(BackupSchedule(), BackupScheduleStore(f).schedule.value)
    }

    private fun attention(r: BackupAttentionReason) = FailureKind.NeedsAttention(r)

    @Test
    fun classify_remote_failures() {
        val expected = mapOf(
            RemoteFailure.AUTHENTICATION to attention(BackupAttentionReason.Credentials),
            RemoteFailure.IDENTITY_REQUIRED to attention(BackupAttentionReason.HostKey),
            RemoteFailure.IDENTITY_CHANGED to attention(BackupAttentionReason.HostKey),
            RemoteFailure.PERMISSION to attention(BackupAttentionReason.Refused),
            RemoteFailure.UNSUPPORTED to attention(BackupAttentionReason.Unsupported),
            RemoteFailure.CONNECTION to FailureKind.Transient,
            RemoteFailure.CANCELLED to FailureKind.Transient,
            RemoteFailure.NOT_FOUND to attention(BackupAttentionReason.Folder),
            RemoteFailure.ALREADY_EXISTS to FailureKind.Transient,
            RemoteFailure.CONFLICT to FailureKind.Transient,
            RemoteFailure.INVALID_PATH to FailureKind.Transient,
            RemoteFailure.NO_SPACE to attention(BackupAttentionReason.Full),
        )
        assertEquals(RemoteFailure.entries.toSet(), expected.keys)
        for ((f, k) in expected) assertEquals(f.name, k, classifyFailure(RemoteStorageException(f)))
    }

    @Test
    fun classify_other_errors() {
        assertEquals(attention(BackupAttentionReason.Permission), classifyFailure(SecurityException()))
        assertEquals(FailureKind.Transient, classifyFailure(IOException()))
        assertEquals(FailureKind.Transient, classifyFailure(IllegalStateException()))
    }

    @Test
    fun retry_decisions() {
        val t = FailureKind.Transient
        for (n in 0..3) assertEquals(RetryDecision.Retry, retryDecision(n, t))
        assertEquals(RetryDecision.GiveUpUntilNextWindow, retryDecision(4, t))
        assertEquals(RetryDecision.GiveUpUntilNextWindow, retryDecision(9, t))
        assertEquals(RetryDecision.StopNeedsAttention, retryDecision(0, attention(BackupAttentionReason.Network)))
    }

    @Test
    fun interrupted_state_round_trips_with_pending() {
        val st = BackupStatus(state = BackupRunState.Interrupted, pending = 12, progressDone = 3, progressTotal = 15)
        assertEquals(st, parseStatus(serializeStatus(st)))
    }
}
