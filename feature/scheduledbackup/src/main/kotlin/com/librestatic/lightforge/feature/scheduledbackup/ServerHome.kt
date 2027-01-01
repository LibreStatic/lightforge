package com.librestatic.lightforge.feature.scheduledbackup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.LocalGallerySuccessColors
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import java.text.NumberFormat

/** One server as the screens show it. */
data class ServerSummary(
    val profile: RemoteProfile,
    val schedule: BackupSchedule,
    val status: BackupStatus,
    /** Files kept there: photos, videos and, when chosen, audio. */
    val safe: Int,
    /** Photos on their way back to the phone, or how the last time ended. */
    val restoring: ServerRestoring? = null,
    /** Whether folders of this server are shown as albums. */
    val hasAlbums: Boolean = false,
    /** Files of the phone that should be there and are not, whatever the last run says; null while not counted. */
    val missing: Int? = null,
) {
    /** Connected only to look at its albums: nobody has said yet where the copies go. */
    val withoutPlan: Boolean
        get() = profile.root == "/" && !schedule.isPeriodic && status.lastSuccessAt == null && safe == 0
}

/** What can be done from the main screen of a server. */
class ServerHomeActions(
    val onBack: () -> Unit,
    val onChooseServer: (String) -> Unit,
    val onAddServer: () -> Unit,
    val onCopyNow: () -> Unit,
    val onPause: () -> Unit,
    val onCancelCopy: () -> Unit,
    val onUpdateAccess: () -> Unit,
    val onReviewIdentity: () -> Unit,
    val onAllowNetwork: () -> Unit,
    val onRestore: () -> Unit,
    val onRestoreProgress: () -> Unit,
    val onSettings: () -> Unit,
    val onCopyChosen: () -> Unit,
    val onHistory: () -> Unit,
    val onRemove: () -> Unit,
    /** Null when the photos already keep their place. */
    val onAllowLocation: (() -> Unit)? = null,
    /** Copies made with the earlier kind of backup, if there are any. */
    val onOlderCopies: (() -> Unit)? = null,
    val onChangeFolder: () -> Unit = {},
)

@Composable
fun ServerHomeContent(
    servers: List<ServerSummary>,
    current: ServerSummary,
    actions: ServerHomeActions,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    BackHandler(onBack = actions.onBack)
    var menu by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val status = current.status
    ServerPage(
        title = stringResource(R.string.server_title),
        onBack = actions.onBack,
        modifier = modifier,
        menu = {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("server-menu")) {
                    Icon(GalleryIcons.More, stringResource(R.string.server_more))
                }
                GalleryDropdownMenu(menu, { menu = false }) {
                    fun pick(action: () -> Unit): () -> Unit = {
                        menu = false
                        action()
                    }
                    GalleryMenuItem(stringResource(R.string.server_copy_chosen), pick(actions.onCopyChosen), icon = GalleryIcons.Image)
                    GalleryMenuItem(stringResource(R.string.server_history), pick(actions.onHistory), icon = GalleryIcons.History)
                    GalleryMenuItem(stringResource(R.string.server_edit), pick(actions.onUpdateAccess), icon = GalleryIcons.Edit)
                    GalleryMenuDivider()
                    GalleryMenuItem(stringResource(R.string.server_remove), pick { removing = true }, icon = GalleryIcons.Trash, destructive = true)
                }
            }
        },
    ) { padding ->
        ServerList(padding, "server-home") {
            item(key = "server") { ServerPicker(servers, current, actions.onChooseServer, actions.onAddServer) }
            item(key = "status") { StatusPlate(current, now) }
            item(key = "action") { MainAction(status, actions) }
            item(key = "times") {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = GalleryShapes.Card,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Fact(GalleryIcons.History, stringResource(R.string.server_last), status.lastSuccessAt?.let { momentText(it, now) } ?: stringResource(R.string.server_never))
                        HorizontalDivider()
                        Fact(GalleryIcons.CalendarMonth, stringResource(R.string.server_next), nextText(current, now))
                    }
                }
            }
            actions.onAllowLocation?.let { allow ->
                item(key = "location") {
                    ServerRow(
                        stringResource(R.string.server_location),
                        GalleryIcons.Place,
                        allow,
                        Modifier.testTag("server-location"),
                        detail = stringResource(R.string.server_location_body),
                    )
                }
            }
            item(key = "restore") {
                val back = current.restoring
                if (back == null || !back.running)
                    ServerRow(stringResource(R.string.server_restore), GalleryIcons.Download, actions.onRestore, Modifier.testTag("server-restore"))
                else
                    ServerRow(
                        stringResource(R.string.server_restoring),
                        GalleryIcons.Download,
                        actions.onRestoreProgress,
                        Modifier.testTag("server-restoring"),
                        detail = stringResource(R.string.server_restoring_count, back.done, back.total),
                    )
            }
            item(key = "settings") {
                ServerRow(stringResource(R.string.server_settings), GalleryIcons.Settings, actions.onSettings, Modifier.testTag("server-settings"))
            }
            actions.onOlderCopies?.let { open ->
                item(key = "older") {
                    ServerRow(
                        stringResource(R.string.server_older),
                        GalleryIcons.Archive,
                        open,
                        Modifier.testTag("server-older"),
                        detail = stringResource(R.string.server_older_body),
                    )
                }
            }
            item(key = "promise") {
                Text(
                    stringResource(R.string.server_never_replaces),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (removing) {
        ServerRemoveDialog(current.profile.name, current.hasAlbums, onDismiss = { removing = false }) {
            removing = false
            actions.onRemove()
        }
    }
}

@Composable
internal fun ServerRemoveDialog(name: String, hasAlbums: Boolean, onDismiss: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(GalleryIcons.Trash, null) },
        title = { Text(stringResource(R.string.server_remove_title, name), textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.server_remove_body))
                Text(stringResource(R.string.server_remove_keeps))
                if (hasAlbums) Text(stringResource(R.string.server_remove_albums))
            }
        },
        confirmButton = {
            Button(
                onClick = onRemove,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                modifier = Modifier.testTag("server-remove-confirm"),
            ) {
                Text(stringResource(R.string.server_remove))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.server_cancel)) } },
    )
}

@Composable
private fun Fact(icon: ImageVector, label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
    }
}

@Composable
private fun nextText(server: ServerSummary, now: Long): String =
    when {
        !server.schedule.isPeriodic -> stringResource(R.string.server_only_manual)
        server.status.state == BackupRunState.NeedsAttention -> stringResource(R.string.server_next_fixed)
        else -> server.status.nextRunAt?.let { momentText(maxOf(it, now), now) } ?: stringResource(R.string.server_next_soon)
    }

/** Says at a glance whether the photos are safe. */
@Composable
private fun StatusPlate(server: ServerSummary, now: Long) {
    val status = server.status
    val colors = MaterialTheme.colorScheme
    val success = LocalGallerySuccessColors.current
    val identity = status.attention == BackupAttentionReason.HostKey
    val (container, content) =
        if (status.waiting) colors.secondaryContainer to colors.onSecondaryContainer
        else when (status.state) {
            BackupRunState.Running -> colors.secondaryContainer to colors.onSecondaryContainer
            BackupRunState.NeedsAttention,
            BackupRunState.Failed -> colors.errorContainer to colors.onErrorContainer
            BackupRunState.Paused,
            BackupRunState.Stopped,
            BackupRunState.Interrupted -> colors.surfaceContainerHighest to colors.onSurface
            BackupRunState.Idle ->
                if (status.lastSuccessAt != null && status.claim(server.missing) == CopyClaim.UpToDate) success.container to success.onContainer
                else colors.secondaryContainer to colors.onSecondaryContainer
        }
    Surface(
        Modifier.fillMaxWidth().testTag("server-status").semantics { liveRegion = LiveRegionMode.Polite },
        shape = GalleryShapes.Sheet,
        color = container,
        contentColor = content,
    ) {
        Column(
            Modifier.padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (status.waiting) {
                PlateIcon(GalleryIcons.History)
                PlateTitle(stringResource(R.string.server_waiting))
                PlateText(stringResource(if (status.waitingForWifi) R.string.server_waiting_wifi else R.string.server_waiting_body))
            } else when (status.state) {
                BackupRunState.Running -> {
                    PlateIcon(GalleryIcons.Refresh)
                    PlateTitle(stringResource(R.string.server_copying))
                    if (status.progressTotal > 0) {
                        val percent = status.progressDone * 100 / status.progressTotal
                        PlateText(stringResource(R.string.server_copying_count, status.progressDone, status.progressTotal, percent), strong = true)
                        GalleryProgressIndicator(
                            { status.progressDone.toFloat() / status.progressTotal },
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            color = content,
                            trackColor = content.copy(alpha = 0.24f),
                        )
                        status.currentName?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        }
                        remainingMinutes(status, now)?.let { PlateText(pluralStringResource(R.plurals.server_minutes_left, it, it)) }
                    } else {
                        PlateText(stringResource(R.string.server_looking))
                    }
                }
                BackupRunState.NeedsAttention -> {
                    PlateIcon(GalleryIcons.Warning)
                    PlateTitle(stringResource(status.attention.title()))
                    PlateText(stringResource(status.attention.body()))
                    // Nobody can say what became of the copies when their folder is gone.
                    if (status.attention != BackupAttentionReason.Folder && status.attention != BackupAttentionReason.Refused)
                        PlateText(stringResource(if (identity) R.string.server_identity_nothing_sent else R.string.server_still_safe), strong = identity)
                }
                BackupRunState.Failed -> {
                    PlateIcon(GalleryIcons.Warning)
                    PlateTitle(stringResource(R.string.server_run_failed))
                    PlateText(stringResource(R.string.server_not_found))
                    PlateText(stringResource(R.string.server_still_safe))
                }
                BackupRunState.Paused,
                BackupRunState.Stopped,
                BackupRunState.Interrupted -> {
                    PlateIcon(GalleryIcons.Pause)
                    PlateTitle(
                        stringResource(
                            when (status.state) {
                                BackupRunState.Paused -> R.string.server_paused
                                BackupRunState.Stopped -> R.string.server_stopped
                                else -> R.string.server_interrupted
                            },
                        ),
                    )
                    SafeCount(server.safe)
                    val left = server.missing ?: status.pending
                    if (left > 0) PlateText(pluralStringResource(R.plurals.server_left, left, left), strong = true)
                    PlateText(stringResource(R.string.server_goes_on))
                }
                BackupRunState.Idle ->
                    if (status.lastSuccessAt == null && server.safe == 0) {
                        PlateIcon(GalleryIcons.Server)
                        PlateTitle(stringResource(R.string.server_not_yet))
                        PlateText(stringResource(R.string.server_not_yet_body))
                    } else {
                        val claim = status.claim(server.missing)
                        PlateIcon(
                            when (claim) {
                                CopyClaim.UpToDate -> GalleryIcons.CheckCircle
                                CopyClaim.Missing -> GalleryIcons.Warning
                                CopyClaim.Counting -> GalleryIcons.Refresh
                            },
                        )
                        PlateTitle(
                            stringResource(
                                when {
                                    claim == CopyClaim.UpToDate -> R.string.server_up_to_date
                                    claim == CopyClaim.Counting -> R.string.server_looking
                                    status.itemsFailed > 0 -> R.string.server_run_partial
                                    else -> R.string.server_not_all
                                },
                            ),
                        )
                        SafeCount(server.safe)
                        if (status.itemsFailed > 0)
                            PlateText(pluralStringResource(R.plurals.server_not_copied, status.itemsFailed, status.itemsFailed))
                        val left = server.missing ?: 0
                        if (left > status.itemsFailed) PlateText(pluralStringResource(R.plurals.server_left, left, left), strong = true)
                        if (claim == CopyClaim.UpToDate) PlateText(stringResource(R.string.server_all_checked))
                    }
            }
        }
    }
}

@Composable
private fun SafeCount(safe: Int) {
    Text(NumberFormat.getIntegerInstance().format(safe), style = MaterialTheme.typography.displaySmall)
    PlateText(pluralStringResource(R.plurals.server_safe, safe), strong = true)
}

/** Null until there is enough to judge by. */
internal fun remainingMinutes(status: BackupStatus, now: Long): Int? {
    val since = status.startedAt ?: return null
    val spent = now - since
    if (status.progressDone < 3 || spent < 10_000) return null
    val left = (status.progressTotal - status.progressDone).coerceAtLeast(0) * (spent / status.progressDone)
    return ((left + 59_999) / 60_000).toInt().coerceIn(1, 24 * 60)
}

@Composable
internal fun PlateIcon(icon: ImageVector) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Icon(icon, null, Modifier.padding(16.dp).size(32.dp))
    }
}

@Composable
internal fun PlateTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
}

@Composable
internal fun PlateText(text: String, strong: Boolean = false) {
    Text(
        text,
        style = if (strong) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
}

private fun BackupAttentionReason?.title(): Int =
    when (this) {
        BackupAttentionReason.Credentials -> R.string.server_access_title
        BackupAttentionReason.HostKey -> R.string.server_identity_changed
        BackupAttentionReason.Permission -> R.string.server_permission_title
        BackupAttentionReason.Unsupported -> R.string.server_not_safe_title
        BackupAttentionReason.Folder -> R.string.server_folder_gone
        BackupAttentionReason.Full -> R.string.server_full_title
        BackupAttentionReason.Refused -> R.string.server_refused_title
        BackupAttentionReason.Network,
        null -> R.string.server_run_failed
    }

internal fun BackupAttentionReason?.body(): Int =
    when (this) {
        BackupAttentionReason.Credentials -> R.string.server_access_body
        BackupAttentionReason.HostKey -> R.string.server_identity_changed_body
        BackupAttentionReason.Permission -> R.string.server_no_permission
        BackupAttentionReason.Unsupported -> R.string.server_not_safe
        BackupAttentionReason.Folder -> R.string.server_folder_gone_body
        BackupAttentionReason.Full -> R.string.server_full_body
        BackupAttentionReason.Refused -> R.string.server_refused_body
        BackupAttentionReason.Network,
        null -> R.string.server_not_found
    }

@Composable
private fun MainAction(status: BackupStatus, actions: ServerHomeActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            status.waiting ->
                OutlinedButton(
                    onClick = actions.onCancelCopy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("server-cancel-copy"),
                ) {
                    Text(stringResource(R.string.server_cancel_copy))
                }
            status.state == BackupRunState.Running -> {
                Main(R.string.server_pause, GalleryIcons.Pause, "server-pause", actions.onPause)
                TextButton(onClick = actions.onCancelCopy, modifier = Modifier.testTag("server-cancel-copy")) {
                    Text(stringResource(R.string.server_cancel_copy))
                }
            }
            status.state == BackupRunState.Paused || status.state == BackupRunState.Stopped || status.state == BackupRunState.Interrupted ->
                Main(R.string.server_continue, GalleryIcons.Play, "server-copy-now", actions.onCopyNow)
            status.state == BackupRunState.NeedsAttention ->
                when (status.attention) {
                    BackupAttentionReason.Credentials -> Main(R.string.server_update_password, GalleryIcons.Lock, "server-fix", actions.onUpdateAccess)
                    BackupAttentionReason.HostKey ->
                        OutlinedButton(
                            onClick = actions.onReviewIdentity,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("server-fix"),
                        ) {
                            Text(stringResource(R.string.server_identity_review))
                        }
                    BackupAttentionReason.Folder, BackupAttentionReason.Refused -> {
                        Main(R.string.server_retry, GalleryIcons.Refresh, "server-copy-now", actions.onCopyNow)
                        TextButton(onClick = actions.onChangeFolder, modifier = Modifier.testTag("server-fix")) {
                            Text(stringResource(R.string.server_folder_other))
                        }
                    }
                    BackupAttentionReason.Permission -> Main(R.string.server_retry, GalleryIcons.Refresh, "server-copy-now", actions.onAllowNetwork)
                    else -> Main(R.string.server_retry, GalleryIcons.Refresh, "server-copy-now", actions.onCopyNow)
                }
            status.state == BackupRunState.Failed -> Main(R.string.server_retry, GalleryIcons.Refresh, "server-copy-now", actions.onCopyNow)
            else -> Main(R.string.server_copy_now, GalleryIcons.Refresh, "server-copy-now", actions.onCopyNow)
        }
    }
}

@Composable
private fun Main(label: Int, icon: ImageVector, tag: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag)) {
        Icon(icon, null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(stringResource(label))
    }
}

/** The server on screen; opens the list when there is something to choose or to add. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerPicker(
    servers: List<ServerSummary>,
    current: ServerSummary,
    onChoose: (String) -> Unit,
    /** Null where a server cannot be added. */
    onAdd: (() -> Unit)?,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        enabled = onAdd != null || servers.size > 1,
        modifier = Modifier.fillMaxWidth().testTag("server-picker"),
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(GalleryIcons.Server, null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.server_server), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(current.profile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onAdd != null || servers.size > 1) Icon(GalleryIcons.ExpandMore, stringResource(R.string.server_choose))
        }
    }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            LazyColumn(
                Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            ) {
                item { ServerTitle(stringResource(R.string.server_choose), stringResource(R.string.server_choose_body), Modifier.padding(bottom = 8.dp)) }
                items(servers, key = { it.profile.id }) { server ->
                    val selected = server.profile.id == current.profile.id
                    val colors = MaterialTheme.colorScheme
                    Surface(
                        onClick = {
                            open = false
                            onChoose(server.profile.id)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("server-choice-${server.profile.name}"),
                        shape = GalleryShapes.Card,
                        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
                    ) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(GalleryIcons.Server, null)
                            Column(Modifier.weight(1f)) {
                                Text(server.profile.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(shortStatus(server), style = MaterialTheme.typography.bodyMedium)
                            }
                            if (selected) Icon(GalleryIcons.CheckCircle, stringResource(R.string.server_chosen))
                        }
                    }
                }
                if (onAdd != null) {
                    item {
                        Button(
                            onClick = {
                                open = false
                                onAdd()
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp).testTag("server-add"),
                        ) {
                            Icon(GalleryIcons.Plus, null, Modifier.padding(end = 8.dp))
                            Text(stringResource(R.string.server_add))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun shortStatus(server: ServerSummary): String {
    val status = server.status
    return when (status.state) {
        BackupRunState.Running ->
            if (status.progressTotal > 0) stringResource(R.string.server_short_copying, status.progressDone * 100 / status.progressTotal)
            else stringResource(R.string.server_copying)
        BackupRunState.NeedsAttention,
        BackupRunState.Failed -> stringResource(R.string.server_short_attention)
        BackupRunState.Paused,
        BackupRunState.Interrupted -> stringResource(R.string.server_paused)
        BackupRunState.Stopped -> stringResource(R.string.server_stopped)
        BackupRunState.Idle ->
            stringResource(
                when {
                    status.lastSuccessAt == null && server.safe == 0 -> R.string.server_not_yet
                    status.claim(server.missing) == CopyClaim.UpToDate -> R.string.server_up_to_date
                    status.claim(server.missing) == CopyClaim.Counting -> R.string.server_looking
                    else -> R.string.server_not_all
                },
            )
    }
}
