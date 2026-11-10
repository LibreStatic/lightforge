package com.librestatic.lightforge.feature.scheduledbackup

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.remotestorage.RemoteProfile

/** What the status card headlines; see [statusCardModel]. */
internal sealed interface BackupCardState {
    data object NoServer : BackupCardState

    data object NeverBackedUp : BackupCardState

    data object UpToDate : BackupCardState

    data class Pending(val count: Int) : BackupCardState

    data class Running(val done: Int, val total: Int) : BackupCardState

    data class Interrupted(val pending: Int) : BackupCardState

    data class NeedsAttention(val reason: BackupAttentionReason?) : BackupCardState

    data object Failed : BackupCardState
}

internal data class BackupCardModel(
    val state: BackupCardState,
    val lastSuccessAt: Long?,
    val pending: Int,
    /** Null when there is nothing scheduled to announce (manual, no server, running, needs attention). */
    val nextRunAt: Long?,
)

/** Pure mapping from schedule, status and chosen server to what the card shows. */
internal fun statusCardModel(
    schedule: BackupSchedule,
    status: BackupStatus,
    profile: RemoteProfile?,
    now: Long,
): BackupCardModel {
    val state =
        when {
            profile == null -> BackupCardState.NoServer
            status.state == BackupRunState.Running ->
                BackupCardState.Running(status.progressDone, status.progressTotal)
            status.state == BackupRunState.Interrupted -> BackupCardState.Interrupted(status.pending)
            status.state == BackupRunState.NeedsAttention -> BackupCardState.NeedsAttention(status.attention)
            status.state == BackupRunState.Failed -> BackupCardState.Failed
            status.lastSuccessAt == null -> BackupCardState.NeverBackedUp
            status.pending > 0 -> BackupCardState.Pending(status.pending)
            else -> BackupCardState.UpToDate
        }
    val showNext =
        schedule.isPeriodic &&
            state != BackupCardState.NoServer &&
            state !is BackupCardState.Running &&
            state !is BackupCardState.NeedsAttention
    return BackupCardModel(
        state = state,
        lastSuccessAt = status.lastSuccessAt,
        pending = status.pending,
        nextRunAt = status.nextRunAt?.takeIf { showNext && it > now },
    )
}

/** Backup status with its primary action, for the top of the Own servers screen. */
@Composable
fun BackupStatusCard(
    schedule: BackupSchedule,
    status: BackupStatus,
    profiles: List<RemoteProfile>,
    onBackUpNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    locationMissing: Boolean = false,
    onAllowLocation: () -> Unit = {},
) {
    val profile = profiles.firstOrNull { it.id == schedule.profileId }
    val now = System.currentTimeMillis()
    val model = statusCardModel(schedule, status, profile, now)
    val state = model.state
    val problem = state is BackupCardState.NeedsAttention || state == BackupCardState.Failed
    Surface(
        modifier = modifier.fillMaxWidth().testTag("backup-status-card"),
        shape = MaterialTheme.shapes.extraLarge,
        color =
            if (problem) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainer,
        contentColor =
            if (problem) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                headline(state),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            when (state) {
                BackupCardState.NoServer ->
                    Text(
                        stringResource(R.string.sb_card_no_server_detail),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                is BackupCardState.Running -> {
                    Text(
                        stringResource(R.string.sb_status_running, state.done, state.total),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    GalleryProgressIndicator(
                        progress = {
                            if (state.total > 0) (state.done.toFloat() / state.total).coerceIn(0f, 1f)
                            else 0f
                        },
                        modifier = Modifier.testTag("backup-status-progress"),
                    )
                }
                else -> Unit
            }
            if (state != BackupCardState.NoServer) {
                model.lastSuccessAt?.let { Detail(stringResource(R.string.sb_status_last, relative(it, now))) }
                if (model.pending > 0 && state !is BackupCardState.Running) {
                    Detail(stringResource(R.string.sb_card_items_pending, model.pending))
                }
                model.nextRunAt?.let { Detail(stringResource(R.string.sb_status_next, relative(it, now))) }
            }
            if (locationMissing && state != BackupCardState.NoServer) {
                Detail(stringResource(R.string.sb_location_missing_detail))
                TextButton(
                    onClick = onAllowLocation,
                    modifier = Modifier.testTag("backup-status-location"),
                ) {
                    Text(stringResource(R.string.sb_location_allow))
                }
            }
            if (state != BackupCardState.NoServer) {
                Button(
                    onClick = if (state is BackupCardState.Running) onCancel else onBackUpNow,
                    modifier = Modifier.testTag("backup-status-action"),
                ) {
                    Text(
                        stringResource(
                            when (state) {
                                is BackupCardState.Running -> R.string.sb_stop
                                is BackupCardState.Interrupted -> R.string.sb_card_continue
                                else -> R.string.sb_now
                            }
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun headline(state: BackupCardState): String =
    when (state) {
        BackupCardState.NoServer -> stringResource(R.string.sb_card_no_server)
        BackupCardState.NeverBackedUp -> stringResource(R.string.sb_status_never)
        BackupCardState.UpToDate -> stringResource(R.string.sb_card_up_to_date)
        is BackupCardState.Pending -> stringResource(R.string.sb_card_pending)
        is BackupCardState.Running -> stringResource(R.string.sb_card_running)
        is BackupCardState.Interrupted ->
            if (state.pending > 0) stringResource(R.string.sb_status_paused, state.pending)
            else stringResource(R.string.sb_status_paused_plain)
        is BackupCardState.NeedsAttention ->
            stringResource(R.string.sb_status_attention, attentionLabel(state.reason))
        BackupCardState.Failed -> stringResource(R.string.sb_status_failed)
    }

private fun relative(ms: Long, now: Long): String =
    DateUtils.getRelativeTimeSpanString(ms, now, DateUtils.MINUTE_IN_MILLIS).toString()
