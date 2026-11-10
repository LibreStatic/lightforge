package com.librestatic.lightforge.feature.scheduledbackup

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.librestatic.lightforge.core.remotestorage.RemoteProfile

/** A folder offered as backup scope; [bucketId] is the MediaStore bucket id. */
data class AlbumOption(val bucketId: Long, val name: String, val count: Int)

private enum class Dialog {
    Server,
    Frequency,
    Content,
    Albums,
}

/** Scheduled backup section for the Own servers screen; state lives with the caller. */
@Composable
fun ScheduledBackupSettings(
    schedule: BackupSchedule,
    status: BackupStatus,
    profiles: List<RemoteProfile>,
    albums: List<AlbumOption>,
    onScheduleChange: (BackupSchedule) -> Unit,
    onBackUpNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    locationMissing: Boolean = false,
    onAllowLocation: () -> Unit = {},
) {
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    val profile = profiles.firstOrNull { it.id == schedule.profileId }
    val running = status.state == BackupRunState.Running
    Column(modifier.fillMaxWidth().testTag("scheduled-backup")) {
        Text(
            stringResource(R.string.sb_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        ListItem(
            onClick = { dialog = Dialog.Server },
            modifier = rowModifier().testTag("scheduled-backup-server"),
            supportingContent = {
                Text(profile?.let { it.name } ?: stringResource(R.string.sb_server_none))
            },
        ) {
            Text(stringResource(R.string.sb_server))
        }
        ListItem(
            onClick = { dialog = Dialog.Frequency },
            modifier = rowModifier().testTag("scheduled-backup-frequency"),
            supportingContent = { Text(frequencyLabel(schedule.frequency)) },
        ) {
            Text(stringResource(R.string.sb_frequency))
        }
        ListItem(
            onClick = { dialog = Dialog.Content },
            modifier = rowModifier().testTag("scheduled-backup-content"),
            supportingContent = { Text(scopeLabel(schedule.scope)) },
        ) {
            Text(stringResource(R.string.sb_content))
        }
        SwitchRow(R.string.sb_unmetered, schedule.unmeteredOnly, "scheduled-backup-unmetered") {
            onScheduleChange(schedule.copy(unmeteredOnly = it))
        }
        SwitchRow(R.string.sb_charging, schedule.chargingOnly, "scheduled-backup-charging") {
            onScheduleChange(schedule.copy(chargingOnly = it))
        }
        SwitchRow(R.string.sb_battery, schedule.batteryNotLow, "scheduled-backup-battery") {
            onScheduleChange(schedule.copy(batteryNotLow = it))
        }
        if (locationMissing) {
            ListItem(
                onClick = onAllowLocation,
                modifier = rowModifier().testTag("scheduled-backup-location"),
                supportingContent = { Text(stringResource(R.string.sb_location_missing_detail)) },
                trailingContent = { TextButton(onClick = onAllowLocation) { Text(stringResource(R.string.sb_location_allow)) } },
            ) {
                Text(stringResource(R.string.sb_location_missing))
            }
        }
        if (running) {
            ListItem(
                onClick = onCancel,
                modifier = rowModifier().testTag("scheduled-backup-cancel"),
                supportingContent = { Text(statusSummary(schedule, status)) },
            ) {
                Text(stringResource(R.string.sb_stop))
            }
        } else {
            val canRun = profile != null
            ListItem(
                onClick = onBackUpNow,
                enabled = canRun,
                modifier = rowModifier().testTag("scheduled-backup-now"),
                supportingContent = {
                    Text(
                        if (canRun) statusSummary(schedule, status)
                        else stringResource(R.string.sb_now_needs_server)
                    )
                },
            ) {
                Text(
                    stringResource(
                        if (status.state == BackupRunState.Interrupted) R.string.sb_now_continue
                        else R.string.sb_now
                    )
                )
            }
        }
    }
    when (dialog) {
        Dialog.Server ->
            ChoiceDialog(
                title = R.string.sb_server,
                options = profiles.map { it.id to (it.name) },
                selected = schedule.profileId,
                emptyText = R.string.sb_server_empty,
                onSelect = { onScheduleChange(schedule.copy(profileId = it)) },
                onDismiss = { dialog = null },
            )
        Dialog.Frequency ->
            ChoiceDialog(
                title = R.string.sb_frequency,
                options = BackupFrequency.entries.map { it to frequencyLabel(it) },
                selected = schedule.frequency,
                onSelect = {
                    onScheduleChange(
                        schedule.copy(frequency = it, enabled = it != BackupFrequency.Manual)
                    )
                },
                onDismiss = { dialog = null },
            )
        Dialog.Content ->
            ChoiceDialog(
                title = R.string.sb_content,
                options = BackupScopeKind.entries.map { it to scopeKindLabel(it) },
                selected = schedule.scope.kind,
                onSelect = {
                    onScheduleChange(schedule.copy(scope = schedule.scope.copy(kind = it)))
                    if (it == BackupScopeKind.Albums) dialog = Dialog.Albums
                },
                onDismiss = { dialog = null },
                keepOpenOn = { it == BackupScopeKind.Albums },
            )
        Dialog.Albums ->
            AlbumDialog(
                albums = albums,
                selected = schedule.scope.albumIds,
                onToggle = { id ->
                    val ids = schedule.scope.albumIds
                    onScheduleChange(
                        schedule.copy(
                            scope = schedule.scope.copy(albumIds = if (id in ids) ids - id else ids + id)
                        )
                    )
                },
                onDismiss = { dialog = null },
            )
        null -> Unit
    }
}

private fun rowModifier(): Modifier = Modifier.fillMaxWidth()

@Composable
private fun SwitchRow(label: Int, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    ListItem(
        onClick = { onChange(!checked) },
        modifier = rowModifier().clip(MaterialTheme.shapes.large).testTag(tag),
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    ) {
        Text(stringResource(label))
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: Int,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    emptyText: Int? = null,
    keepOpenOn: (T) -> Boolean = { false },
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            if (options.isEmpty() && emptyText != null) {
                Text(stringResource(emptyText))
            } else {
                LazyColumn {
                    items(options, key = { it.first.toString() }) { (value, label) ->
                        ListItem(
                            onClick = {
                                onSelect(value)
                                if (!keepOpenOn(value)) onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            trailingContent = {
                                RadioButton(selected = value == selected, onClick = null)
                            },
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sb_close)) }
        },
    )
}

@Composable
private fun AlbumDialog(
    albums: List<AlbumOption>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sb_albums_title)) },
        text = {
            if (albums.isEmpty()) {
                Text(stringResource(R.string.sb_albums_empty))
            } else {
                LazyColumn {
                    items(albums, key = { it.bucketId }) { album ->
                        ListItem(
                            onClick = { onToggle(album.bucketId) },
                            modifier = Modifier.fillMaxWidth(),
                            supportingContent = { Text(album.count.toString()) },
                            trailingContent = {
                                Checkbox(checked = album.bucketId in selected, onCheckedChange = null)
                            },
                        ) {
                            Text(album.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.sb_close)) }
        },
    )
}

@Composable
private fun frequencyLabel(frequency: BackupFrequency): String =
    stringResource(
        when (frequency) {
            BackupFrequency.Manual -> R.string.sb_freq_manual
            BackupFrequency.Every12Hours -> R.string.sb_freq_12h
            BackupFrequency.Daily -> R.string.sb_freq_daily
            BackupFrequency.Weekly -> R.string.sb_freq_weekly
        }
    )

@Composable
private fun scopeKindLabel(kind: BackupScopeKind): String =
    stringResource(
        when (kind) {
            BackupScopeKind.NewSinceLast -> R.string.sb_content_new
            BackupScopeKind.All -> R.string.sb_content_all
            BackupScopeKind.Albums -> R.string.sb_content_albums
        }
    )

@Composable
private fun scopeLabel(scope: BackupScope): String =
    if (scope.kind == BackupScopeKind.Albums) {
        stringResource(R.string.sb_content_albums_count, scope.albumIds.size)
    } else {
        scopeKindLabel(scope.kind)
    }

@Composable
private fun statusSummary(schedule: BackupSchedule, status: BackupStatus): String {
    val context = LocalContext.current
    fun time(ms: Long) =
        DateUtils.formatDateTime(
            context,
            ms,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        )
    val parts = mutableListOf<String>()
    when (status.state) {
        BackupRunState.Running ->
            return stringResource(R.string.sb_status_running, status.progressDone, status.progressTotal)
        BackupRunState.NeedsAttention ->
            parts += stringResource(R.string.sb_status_attention, attentionLabel(status.attention))
        BackupRunState.Failed -> parts += stringResource(R.string.sb_status_failed)
        BackupRunState.Interrupted ->
            parts +=
                if (status.pending > 0) stringResource(R.string.sb_status_paused, status.pending)
                else stringResource(R.string.sb_status_paused_plain)
        BackupRunState.Idle -> Unit
    }
    val last = status.lastSuccessAt
    if (last == null) {
        if (parts.isEmpty()) parts += stringResource(R.string.sb_status_never)
    } else {
        parts += stringResource(R.string.sb_status_last, time(last))
        parts += stringResource(R.string.sb_status_copied, status.itemsCopied)
        if (status.itemsFailed > 0) parts += stringResource(R.string.sb_status_failed_items, status.itemsFailed)
        if (status.pending > 0 && status.state != BackupRunState.Interrupted) parts += stringResource(R.string.sb_status_pending, status.pending)
    }
    val plan = schedule.toPeriodicPlan()
    if (plan != null && status.state != BackupRunState.NeedsAttention) {
        val next = status.nextRunAt
        if (next != null) parts += stringResource(R.string.sb_status_next, time(next))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun attentionLabel(reason: BackupAttentionReason?): String =
    stringResource(
        when (reason) {
            BackupAttentionReason.Credentials -> R.string.sb_attention_credentials
            BackupAttentionReason.HostKey -> R.string.sb_attention_host_key
            BackupAttentionReason.Permission -> R.string.sb_attention_permission
            BackupAttentionReason.Unsupported -> R.string.sb_attention_unsupported
            BackupAttentionReason.Network -> R.string.sb_attention_network
            null -> R.string.sb_attention_unknown
        }
    )
