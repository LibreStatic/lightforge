package com.librestatic.lightforge.feature.scheduledbackup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySwitchSettingRow

@Composable
fun ServerSettingsContent(
    servers: List<ServerSummary>,
    current: ServerSummary,
    folder: String,
    albums: List<AlbumOption>,
    onChooseServer: (String) -> Unit,
    onEditServer: () -> Unit,
    onChangeFolder: () -> Unit,
    onChange: (BackupSchedule) -> Unit,
    onAddServer: () -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Whether audio is copied too; null leaves the choice out. */
    includeAudio: Boolean? = null,
    onIncludeAudioChange: (Boolean) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    var removing by rememberSaveable { mutableStateOf(false) }
    ServerPage(stringResource(R.string.server_settings), onBack, modifier) { padding ->
        ServerList(padding, "server-settings-list") {
            item { ServerPicker(servers, current, onChooseServer, null) }
            item {
                ServerRow(
                    stringResource(R.string.server_server),
                    GalleryIcons.Server,
                    onEditServer,
                    Modifier.testTag("server-edit"),
                    detail = "${current.profile.host} · ${current.profile.protocol.label}",
                )
            }
            item {
                ServerRow(
                    stringResource(R.string.server_folder),
                    GalleryIcons.Folder,
                    onChangeFolder,
                    Modifier.testTag("server-change-folder"),
                    detail = folder.ifEmpty { current.profile.host },
                )
            }
            item(key = "what") { ServerWhat(current.schedule, albums, onChange) }
            if (includeAudio != null) {
                item(key = "audio") {
                    GallerySwitchSettingRow(
                        stringResource(R.string.server_include_audio),
                        includeAudio,
                        onIncludeAudioChange,
                        Modifier.testTag("server-include-audio"),
                    )
                }
            }
            item(key = "when") { ServerWhen(current.schedule, onChange) }
            item(key = "conditions") { ServerConditions(current.schedule, onChange) }
            item {
                FilledTonalButton(onAddServer, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp).testTag("server-add")) {
                    Icon(GalleryIcons.Plus, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.server_add_another))
                }
            }
            item {
                OutlinedButton(
                    onClick = { removing = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("server-remove"),
                ) {
                    Text(stringResource(R.string.server_remove))
                }
            }
            item {
                Text(
                    stringResource(R.string.server_kept_there),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (removing) {
        ServerRemoveDialog(current.profile.name, current.hasAlbums, onDismiss = { removing = false }) {
            removing = false
            onRemove()
        }
    }
}

@Composable
fun ServerHistoryContent(
    servers: List<ServerSummary>,
    current: ServerSummary,
    runs: List<BackupRun>,
    onChooseServer: (String) -> Unit,
    onUpdateAccess: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    BackHandler(onBack = onBack)
    val days = runs.groupBy { dayOf(it.endedAt) }
    ServerPage(stringResource(R.string.server_history), onBack, modifier) { padding ->
        if (runs.isEmpty()) {
            GalleryNoticePage(
                Modifier.testTag("server-history"),
                padding,
                header = { ServerPicker(servers, current, onChooseServer, null) },
            ) {
                GalleryEmptyState(
                    stringResource(R.string.server_no_history),
                    stringResource(R.string.server_no_history_body),
                    icon = GalleryIcons.History,
                )
            }
        } else ServerList(padding, "server-history") {
            item { ServerPicker(servers, current, onChooseServer, null) }
            days.forEach { (day, ofDay) ->
                item(key = "day-$day") { ServerSection(dayText(day, now)) }
                items(ofDay, key = { "run-${it.endedAt}" }) { run ->
                    // Only the latest run can still be waiting for the person.
                    val fixable =
                        run === runs.first() && run.attention == BackupAttentionReason.Credentials &&
                            current.status.attention == BackupAttentionReason.Credentials
                    RunCard(run, onUpdateAccess.takeIf { fixable })
                }
            }
        }
    }
}

@Composable
private fun RunCard(run: BackupRun, onFix: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val bad = run.end == BackupRunEnd.NeedsAttention || run.end == BackupRunEnd.Failed
    val good = run.end == BackupRunEnd.Completed
    Surface(
        Modifier.fillMaxWidth(),
        shape = GalleryShapes.Card,
        color = if (bad) colors.errorContainer else colors.surfaceContainerHigh,
        contentColor = if (bad) colors.onErrorContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                val icon =
                    when {
                        good -> GalleryIcons.CheckCircle
                        bad || run.end == BackupRunEnd.Partial -> GalleryIcons.Warning
                        else -> GalleryIcons.Pause
                    }
                Icon(icon, null)
                Column(Modifier.weight(1f)) {
                    Text(
                        "${timeText(run.endedAt)} · ${stringResource(run.end.title())}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (bad) Text(stringResource(run.attention.body()), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        pluralStringResource(R.plurals.server_files_checked, run.copied, run.copied),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (run.left > 0) {
                        Text(pluralStringResource(R.plurals.server_left, run.left, run.left), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (onFix != null) {
                Button(onFix, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(GalleryIcons.Lock, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.server_update_password))
                }
            }
        }
    }
}

private fun BackupRunEnd.title(): Int =
    when (this) {
        BackupRunEnd.Completed -> R.string.server_run_completed
        BackupRunEnd.Partial -> R.string.server_run_partial
        BackupRunEnd.NeedsAttention,
        BackupRunEnd.Failed -> R.string.server_run_failed
        BackupRunEnd.Paused -> R.string.server_run_paused
        BackupRunEnd.Cancelled -> R.string.server_run_cancelled
        BackupRunEnd.Interrupted -> R.string.server_interrupted
    }
