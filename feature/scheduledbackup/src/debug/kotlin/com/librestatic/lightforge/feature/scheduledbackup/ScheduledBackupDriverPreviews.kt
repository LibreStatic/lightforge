package com.librestatic.lightforge.feature.scheduledbackup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol

// Debug-only, zero-argument entry points for tools/compose-driver. They run the real screens of
// "Copies on your server" on fake state; nothing here touches the network or WorkManager.

private val nas =
    RemoteProfile(
        id = "11111111-1111-4111-8111-111111111111",
        name = "Home NAS",
        protocol = RemoteProtocol.SFTP,
        host = "nas.local",
        username = "photos",
        root = "/home/photos/Phone",
    )
private val office =
    RemoteProfile(
        id = "22222222-2222-4222-8222-222222222222",
        name = "Office",
        protocol = RemoteProtocol.SMB,
        host = "files.office.lan",
        username = "photos",
        root = "/lightforge",
        share = "archive",
    )
private val albums = listOf(AlbumOption(1, "Camera", 1240), AlbumOption(2, "Screenshots", 310), AlbumOption(3, "WhatsApp Images", 87))
private const val Hour = 3_600_000L
private val now = System.currentTimeMillis()
private val done = BackupStatus(lastSuccessAt = now - 2 * Hour, nextRunAt = now + 22 * Hour, itemsCopied = 42)
private val copies =
    (1..14).map { ServerCopy.of("LF-$it-7-PXL_${20260100 + it}.${if (it % 5 == 0) "mp4" else "jpg"}", 4_200_000L, now - (it % 3) * 24 * Hour)!! }

private fun schedule(server: RemoteProfile) =
    BackupSchedule(true, BackupFrequency.Daily, server.id, BackupScope(BackupScopeKind.All), chargingOnly = false)

private fun summary(status: BackupStatus = done, server: RemoteProfile = nas, restoring: ServerRestoring? = null) =
    ServerSummary(server, schedule(server), status, 1284, restoring)

@Composable
private fun Host(content: @Composable () -> Unit) = LightforgeTheme { Surface(Modifier.fillMaxSize(), content = content) }

@Composable
private fun Home(status: BackupStatus, restoring: ServerRestoring? = null) = Host {
    val current = summary(status, restoring = restoring)
    val nothing = {}
    ServerHomeContent(
        listOf(current, summary(server = office)),
        current,
        ServerHomeActions(
            nothing, {}, nothing, nothing, nothing, nothing, nothing, nothing, nothing, nothing, nothing, nothing, nothing, nothing, nothing,
            onAllowLocation = nothing.takeIf { status.lastSuccessAt == null },
        ),
    )
}

@Composable
private fun Picture(name: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.background(listOf(colors.primaryContainer, colors.tertiaryContainer, colors.secondaryContainer)[name.hashCode().mod(3)]))
}

@Composable
fun ServerWelcomePreview() = Host { ServerWelcomeContent({}, {}) }

@Composable
fun ServerConnectPreview() = Host {
    ServerConnectContent(listOf(RemoteProtocol.SFTP, RemoteProtocol.SMB), null, null, null, false, null, {}, { _, _ -> }, {})
}

@Composable
fun ServerConnectWrongPreview() = Host {
    ServerConnectContent(listOf(RemoteProtocol.SFTP, RemoteProtocol.SMB), nas, null, null, false, RemoteFailure.AUTHENTICATION, {}, { _, _ -> }, {})
}

@Composable
fun ServerIdentityPreview() = Host { ServerIdentityContent(nas, "SHA256:q0m9Xf1Z3J8uY7aLr2Vt5cWb6NdKe4HsPg0TiOyUxAE", {}, {}, {}) }

@Composable
fun ServerIdentityChangedPreview() = Host { ServerIdentityContent(nas, "SHA256:q0m9Xf1Z3J8uY7aLr2Vt5cWb6NdKe4HsPg0TiOyUxAE", {}, {}, {}, changed = true) }

@Composable
fun ServerFolderPreview() {
    var path by remember { mutableStateOf(listOf("home", "photos")) }
    Host { ServerFolderContent("Home NAS", ServerFolderState(path, listOf("Documents", "Music", "Phone")), true, { path = it }, {}, {}, {}, {}) }
}

@Composable
fun ServerPlanPreview() {
    var plan by remember { mutableStateOf(schedule(nas)) }
    Host { ServerPlanContent("Home NAS", "home / photos / Phone", plan, albums, { plan = it }, {}, {}) }
}

@Composable
fun ServerHomePreview() = Home(done)

@Composable
fun ServerHomeNewPreview() = Home(BackupStatus(nextRunAt = now + Hour))

@Composable
fun ServerHomeWaitingPreview() = Home(BackupStatus(waiting = true))

@Composable
fun ServerHomeRunningPreview() =
    Home(
        BackupStatus(
            BackupRunState.Running,
            lastSuccessAt = now - 26 * Hour,
            progressDone = 86,
            progressTotal = 240,
            startedAt = now - 200_000,
            currentName = "PXL_20260104_181530123.jpg",
        )
    )

@Composable
fun ServerHomePausedPreview() = Home(BackupStatus(BackupRunState.Paused, lastSuccessAt = now - 26 * Hour, pending = 154))

@Composable
fun ServerHomeAccessPreview() =
    Home(BackupStatus(BackupRunState.NeedsAttention, attention = BackupAttentionReason.Credentials, lastSuccessAt = now - 50 * Hour))

@Composable
fun ServerHomeIdentityPreview() =
    Home(BackupStatus(BackupRunState.NeedsAttention, attention = BackupAttentionReason.HostKey, lastSuccessAt = now - 50 * Hour))

@Composable
fun ServerSettingsPreview() {
    var plan by remember { mutableStateOf(schedule(nas)) }
    var audio by remember { mutableStateOf(false) }
    val current = summary().copy(schedule = plan)
    Host { ServerSettingsContent(listOf(current, summary(server = office)), current, "home / photos / Phone", albums, {}, {}, {}, { plan = it }, {}, {}, {}, includeAudio = audio, onIncludeAudioChange = { audio = it }) }
}

@Composable
fun ServerHistoryPreview() = Host {
    ServerHistoryContent(
        listOf(summary()),
        summary(),
        listOf(
            BackupRun(now - Hour, BackupRunEnd.Completed, 42),
            BackupRun(now - 25 * Hour, BackupRunEnd.NeedsAttention, 0, 12, BackupAttentionReason.Credentials),
            BackupRun(now - 50 * Hour, BackupRunEnd.Partial, 18, 2),
            BackupRun(now - 80 * Hour, BackupRunEnd.Paused, 30, 120),
        ),
        {},
        {},
        {},
    )
}

private val days = copyDays(copies) { it / (24 * Hour) }

@Composable
fun ServerRestoreDaysPreview() = Host {
    ServerRestoreDaysContent(listOf(summary()), summary(), days, null, { copy, modifier -> Picture(copy.name, modifier) }, {}, {}, {}, {}, onOlderCopies = {})
}

@Composable
fun ServerRestoreEmptyPreview() = Host {
    ServerRestoreDaysContent(listOf(summary()), summary(), emptyList(), null, { _, _ -> }, {}, {}, {}, {})
}

@Composable
fun ServerRestoreReadingPreview() = Host {
    ServerRestoreDaysContent(listOf(summary()), summary(), null, null, { _, _ -> }, {}, {}, {}, {})
}

@Composable
fun ServerRestoreFailedPreview() = Host {
    ServerRestoreDaysContent(listOf(summary()), summary(), null, RemoteFailure.AUTHENTICATION, { _, _ -> }, {}, {}, {}, {}, onOlderCopies = {})
}

@Composable
fun ServerHistoryEmptyPreview() = Host { ServerHistoryContent(listOf(summary()), summary(), emptyList(), {}, {}, {}) }

@Composable
fun ServerPickReadingPreview() = Host { ServerPickContent(listOf(summary()), summary(), null, { _, _ -> }, {}, {}, {}) }

@Composable
fun ServerPickEmptyPreview() = Host { ServerPickContent(listOf(summary()), summary(), emptyList(), { _, _ -> }, {}, {}, {}) }

@Composable
fun ServerRestorePreview() = Host {
    ServerRestoreContent("Home NAS", days.first(), null, { copy, modifier -> Picture(copy.name, modifier) }, {}, { _, _ -> }, {})
}

@Composable
fun ServerRestoringPreview() = Host { ServerRestoringContent(ServerRestoring(true, 12, 40, 10, 2), {}, {}) }

/** The photos are still being counted. */
@Composable
fun ServerRestoringReadingPreview() = Host { ServerRestoringContent(ServerRestoring(true), {}, {}) }

@Composable
fun ServerRestoringWaitingPreview() = Host { ServerRestoringContent(ServerRestoring(true, 12, 40, 10, 2, waiting = true), {}, {}) }

@Composable
fun ServerRestoredNonePreview() = Host { ServerRestoringContent(ServerRestoring(false), {}, {}) }

@Composable
fun ServerRestoredPreview() = Host { ServerRestoringContent(ServerRestoring(false, 40, 40, 36, 3, 1), {}, {}) }

@Composable
fun ServerPickPreview() = Host {
    ServerPickContent(
        listOf(summary()),
        summary(),
        (1L..20L).map { PhonePhoto(it, "PXL_$it.jpg", it % 6 == 0L, 3_000_000, now - it * 9 * Hour, it % 4 == 0L) },
        { photo, modifier -> Picture(photo.name, modifier) },
        {},
        {},
        {},
    )
}

@Composable
fun ServerFolderGonePreview() =
    Home(BackupStatus(BackupRunState.NeedsAttention, attention = BackupAttentionReason.Folder, lastSuccessAt = now - 50 * Hour))

@Composable
fun ServerSomeMissingPreview() = Home(done.copy(itemsFailed = 3))

@Composable
fun ServerRestoreSettingsPreview() = Host {
    ServerRestoreDaysContent(listOf(summary()), summary(), days, null, { copy, modifier -> Picture(copy.name, modifier) }, {}, {}, {}, {}, onRestoreSettings = {})
}

@Composable
fun ServerSettingsChoicePreview() = Host {
    val now = System.currentTimeMillis()
    ServerSettingsChoiceDialog(
        ServerSettingsFile.ordered(listOf(
            ServerSettingsChoice(ServerSettingsEntry("lightforge-settings-a.json", now - 40L * 86_400_000, false), 2, 5, 128),
            ServerSettingsChoice(ServerSettingsEntry("lightforge-settings-b.json", now - 3_600_000, true), 1, 0, 0),
            ServerSettingsChoice(ServerSettingsEntry("lightforge-settings-c.json", now - 400L * 86_400_000, false), 0, 0, 0),
        )),
        onChoose = {},
        onDismiss = {},
        now = now,
    )
}
