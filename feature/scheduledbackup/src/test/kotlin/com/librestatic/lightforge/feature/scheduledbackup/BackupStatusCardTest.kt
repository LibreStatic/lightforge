package com.librestatic.lightforge.feature.scheduledbackup

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupStatusCardTest {
    private val profile =
        RemoteProfile(
            id = "11111111-1111-4111-8111-111111111111",
            name = "NAS",
            protocol = RemoteProtocol.SFTP,
            host = "nas.local",
            username = "u",
            root = "/b",
        )
    private val daily = BackupSchedule(true, BackupFrequency.Daily, profile.id)
    private val now = 1_000_000L

    private fun model(status: BackupStatus, schedule: BackupSchedule = daily, p: RemoteProfile? = profile) =
        statusCardModel(schedule, status, p, now)

    @Test
    fun no_server_wins_over_everything() {
        val m = model(BackupStatus(state = BackupRunState.Running), p = null)
        assertEquals(BackupCardState.NoServer, m.state)
        assertNull(m.nextRunAt)
    }

    @Test
    fun never_backed_up() =
        assertEquals(BackupCardState.NeverBackedUp, model(BackupStatus()).state)

    @Test
    fun up_to_date_with_next_run() {
        val m = model(BackupStatus(lastSuccessAt = 10, nextRunAt = now + 5))
        assertEquals(BackupCardState.UpToDate, m.state)
        assertEquals(now + 5, m.nextRunAt)
        assertEquals(10L, m.lastSuccessAt)
    }

    @Test
    fun pending_items() =
        assertEquals(BackupCardState.Pending(3), model(BackupStatus(lastSuccessAt = 10, pending = 3)).state)

    @Test
    fun running_reports_progress_and_hides_next() {
        val m = model(BackupStatus(BackupRunState.Running, progressDone = 2, progressTotal = 9, nextRunAt = now + 5))
        assertEquals(BackupCardState.Running(2, 9), m.state)
        assertNull(m.nextRunAt)
    }

    @Test
    fun interrupted_keeps_pending() =
        assertEquals(BackupCardState.Interrupted(120), model(BackupStatus(BackupRunState.Interrupted, pending = 120)).state)

    @Test
    fun needs_attention_carries_reason_and_hides_next() {
        val m = model(BackupStatus(BackupRunState.NeedsAttention, attention = BackupAttentionReason.HostKey, nextRunAt = now + 5))
        assertEquals(BackupCardState.NeedsAttention(BackupAttentionReason.HostKey), m.state)
        assertNull(m.nextRunAt)
    }

    @Test
    fun failed() = assertEquals(BackupCardState.Failed, model(BackupStatus(BackupRunState.Failed)).state)

    @Test
    fun manual_schedule_has_no_next_run() {
        val manual = daily.copy(enabled = false, frequency = BackupFrequency.Manual)
        assertNull(model(BackupStatus(lastSuccessAt = 1, nextRunAt = now + 5), manual).nextRunAt)
    }

    @Test
    fun past_next_run_is_dropped() =
        assertNull(model(BackupStatus(lastSuccessAt = 1, nextRunAt = now - 1)).nextRunAt)
}
