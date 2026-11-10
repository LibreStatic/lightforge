package com.librestatic.lightforge.feature.remotebackup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.remotestorage.RemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.RemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.feature.scheduledbackup.BackupAttentionReason
import com.librestatic.lightforge.feature.scheduledbackup.BackupFrequency
import com.librestatic.lightforge.feature.scheduledbackup.BackupRunState
import com.librestatic.lightforge.feature.scheduledbackup.BackupSchedule
import com.librestatic.lightforge.feature.scheduledbackup.BackupStatus
import com.librestatic.lightforge.feature.scheduledbackup.BackupStatusCard

// Debug-only, zero-argument entry point for tools/compose-driver. It runs the real
// RemoteBackupContent on a real controller whose services are inert fakes (no network, no vault).

/** Own-server backup with two saved servers, the first one selected and no sources chosen. */
@Composable
fun RemoteBackupPreview() {
    RemoteBackupFixture(servers = true)
}

private val hour = 3_600_000L

@Composable
private fun RemoteBackupWithCard(status: BackupStatus, locationMissing: Boolean = false) {
    RemoteBackupFixture(servers = true) { controller ->
        val profiles by controller.profiles.collectAsState()
        BackupStatusCard(
            schedule =
                BackupSchedule(
                    enabled = true,
                    frequency = BackupFrequency.Daily,
                    profileId = profiles.firstOrNull()?.id.orEmpty(),
                ),
            status = status,
            profiles = profiles,
            onBackUpNow = {},
            onCancel = {},
            locationMissing = locationMissing,
        )
    }
}

/** Own servers screen with the real automatic-backup status card, a backup running. */
@Composable
fun RemoteBackupCardRunningPreview() {
    RemoteBackupWithCard(
        BackupStatus(
            state = BackupRunState.Running,
            lastSuccessAt = System.currentTimeMillis() - 26 * hour,
            progressDone = 17,
            progressTotal = 230,
        )
    )
}

/** Own servers screen with the real status card asking the user to fix the credentials. */
@Composable
fun RemoteBackupCardAttentionPreview() {
    RemoteBackupWithCard(
        BackupStatus(
            state = BackupRunState.NeedsAttention,
            attention = BackupAttentionReason.Credentials,
            lastSuccessAt = System.currentTimeMillis() - 50 * hour,
        )
    )
}

/** Own servers screen with the real status card, everything up to date. */
@Composable
fun RemoteBackupCardUpToDatePreview() {
    RemoteBackupWithCard(
        BackupStatus(
            lastSuccessAt = System.currentTimeMillis() - 2 * hour,
            nextRunAt = System.currentTimeMillis() + 22 * hour,
            itemsCopied = 42,
        ),
        locationMissing = true,
    )
}

/** No server configured yet. */
@Composable
fun RemoteBackupNoServerPreview() {
    RemoteBackupFixture(servers = false)
}

@Composable
private fun RemoteBackupFixture(servers: Boolean, header: @Composable (RemoteBackupController) -> Unit = {}) {
    val context = LocalContext.current
    val controller = remember {
        RemoteBackupController(
            context,
            RemoteBackupServices(
                RemoteConnectionFactory { _, _, _ -> error("No network in the driver") },
                object : RemoteCredentialVault {
                    override fun save(profileId: String, credentials: RemoteCredentials) {}

                    override fun load(profileId: String): RemoteCredentials? = null

                    override fun delete(profileId: String) {}
                },
                null,
                RemoteRestoreBridge { _, _, _, _, _, _ -> "fixture" },
                { true },
            ),
        ) {}
    }
    LaunchedEffect(controller) {
        if (!servers) return@LaunchedEffect
        controller.saveProfile(
            RemoteProfile(
                name = "Home NAS",
                protocol = RemoteProtocol.SFTP,
                host = "nas.local",
                username = "photos",
                root = "/backups",
            ),
            RemoteCredentials.Password("pw".toCharArray()),
        )
        controller.saveProfile(
            RemoteProfile(
                name = "Office share",
                protocol = RemoteProtocol.SMB,
                host = "files.office.lan",
                username = "photos",
                root = "/lightforge",
                share = "archive",
            ),
            RemoteCredentials.Password("pw".toCharArray()),
        )
    }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            RemoteBackupContent(controller, onBack = {}, headerContent = { header(controller) })
        }
    }
}
