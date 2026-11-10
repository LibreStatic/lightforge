package com.librestatic.lightforge.feature.scheduledbackup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol

// Debug-only, zero-argument entry points for tools/compose-driver. They run the real
// ScheduledBackupSettings on fake state; nothing here touches the network or WorkManager.

private val previewProfiles =
    listOf(
        RemoteProfile(
            id = "11111111-1111-4111-8111-111111111111",
            name = "Home NAS",
            protocol = RemoteProtocol.SFTP,
            host = "nas.local",
            username = "photos",
            root = "/backups",
        ),
        RemoteProfile(
            id = "22222222-2222-4222-8222-222222222222",
            name = "Office share",
            protocol = RemoteProtocol.SMB,
            host = "files.office.lan",
            username = "photos",
            root = "/lightforge",
            share = "archive",
        ),
    )

private val previewAlbums =
    listOf(
        AlbumOption(1, "Camera", 1240),
        AlbumOption(2, "Screenshots", 310),
        AlbumOption(3, "WhatsApp Images", 87),
    )

@Composable
private fun PreviewHost(initial: BackupSchedule, status: BackupStatus, locationMissing: Boolean = false) {
    var schedule by remember { mutableStateOf(initial) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            ScheduledBackupSettings(
                schedule = schedule,
                status = status,
                profiles = previewProfiles,
                albums = previewAlbums,
                onScheduleChange = { schedule = it },
                onBackUpNow = {},
                onCancel = {},
                locationMissing = locationMissing,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

/** A daily schedule to the first server, last run finished with one failure. */
@Composable
fun ScheduledBackupSchedulePreview() {
    PreviewHost(
        BackupSchedule(
            enabled = true,
            frequency = BackupFrequency.Daily,
            profileId = previewProfiles.first().id,
            scope = BackupScope(BackupScopeKind.Albums, setOf(1L, 2L)),
        ),
        BackupStatus(
            lastSuccessAt = 1_760_000_000_000,
            lastRunAt = 1_760_000_000_000,
            itemsCopied = 42,
            itemsFailed = 1,
            pending = 1,
        ),
    )
}

/** A backup in progress with its cancel row. */
@Composable
fun ScheduledBackupRunningPreview() {
    PreviewHost(
        BackupSchedule(
            enabled = true,
            frequency = BackupFrequency.Every12Hours,
            profileId = previewProfiles.first().id,
        ),
        BackupStatus(state = BackupRunState.Running, progressDone = 17, progressTotal = 230),
    )
}

/** Automatic backup on, but photos are copied without their location until it is allowed. */
@Composable
fun ScheduledBackupLocationNotePreview() {
    PreviewHost(
        BackupSchedule(
            enabled = true,
            frequency = BackupFrequency.Daily,
            profileId = previewProfiles.first().id,
        ),
        BackupStatus(lastSuccessAt = 1_760_000_000_000, lastRunAt = 1_760_000_000_000, itemsCopied = 42),
        locationMissing = true,
    )
}

/** A backup the system stopped part-way: "Paused, n left" and a continue row. */
@Composable
fun ScheduledBackupPausedPreview() {
    PreviewHost(
        BackupSchedule(
            enabled = true,
            frequency = BackupFrequency.Daily,
            profileId = previewProfiles.first().id,
        ),
        BackupStatus(state = BackupRunState.Interrupted, pending = 120, progressDone = 110, progressTotal = 230),
    )
}
