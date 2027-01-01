package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private val DayChoices = listOf(7, 30, 90)

/** What was used since it began to be counted: by network, by activity and by day. */
@Composable
internal fun ColumnScope.StatisticsHistory(history: RemoteHistory, today: LocalDate, onReset: (RemoteNetworkKind?) -> Unit) {
    val format = rememberStatisticsFormat()
    val networks = history.usedNetworks()
    if (networks.isEmpty()) {
        Text(stringResource(R.string.remote_statistics_empty), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.remote_statistics_empty_help),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    var chosen by rememberSaveable { mutableStateOf<RemoteNetworkKind?>(null) }
    // It may be gone after a reset, or not be in the album that was chosen now.
    val network = chosen?.takeIf { wanted -> networks.any { it.first == wanted } }
    val shown = if (network == null) history else history.of(network)
    var asking by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(R.string.remote_statistics_total), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(format.size(shown.traffic.total), style = MaterialTheme.typography.headlineMedium)
        history.sinceOf(network)?.let {
            Text(
                stringResource(R.string.remote_statistics_since, format.date(it)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BothWays(shown.traffic, format)
    }

    SectionTitle(stringResource(R.string.remote_statistics_by_network))
    val all = history.traffic.total
    if (networks.size == 1) {
        NameAndValue(stringResource(networks[0].first.label)) { Figure(format.size(all)) }
    } else {
        Column(Modifier.selectableGroup()) {
            NetworkRow(stringResource(R.string.remote_statistics_every_network), format.size(all), network == null) { chosen = null }
            networks.forEach { (kind, traffic) ->
                NetworkRow(stringResource(kind.label), format.size(traffic.total) + " · " + format.share(traffic.total, all), network == kind) { chosen = kind }
            }
        }
    }

    SectionTitle(stringResource(R.string.remote_statistics_by_activity))
    val activities = shown.byActivity
    val used = ActivityOrder.filter { (activities[it]?.total ?: 0) > 0 }
    PartsBar(used.map { activityColor(it) to activities.getValue(it).total })
    used.forEach { activity ->
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(activity.icon, null, Modifier.size(20.dp), tint = activityColor(activity))
            NameAndValue(stringResource(activity.kindLabel), Modifier.weight(1f)) { BothWays(activities.getValue(activity), format) }
        }
    }

    Days(history, network, today, format)

    TextButton(onClick = { asking = true }, modifier = Modifier.align(Alignment.End).testTag("statistics-reset")) {
        Text(stringResource(R.string.remote_statistics_reset))
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.remote_statistics_reset_title)) },
            text = {
                Text(
                    if (network == null) stringResource(R.string.remote_statistics_reset_all)
                    else stringResource(R.string.remote_statistics_reset_network, stringResource(network.label)),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        onReset(network)
                    },
                ) { Text(stringResource(R.string.remote_statistics_reset_confirm)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.remote_albums_cancel)) } },
        )
    }
}

@Composable
private fun Figure(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun NetworkRow(name: String, figure: String, selected: Boolean, onSelect: () -> Unit) =
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onSelect),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        NameAndValue(name, Modifier.weight(1f)) { Figure(figure) }
    }

@Composable
private fun Days(history: RemoteHistory, network: RemoteNetworkKind?, today: LocalDate, format: StatisticsFormat) {
    var count by rememberSaveable { mutableIntStateOf(DayChoices.first()) }
    // Counted from today, so that it stays on the same day with more or fewer of them.
    var ago by rememberSaveable { mutableIntStateOf(0) }
    val days = remember(history, today, count, network) { lastDays(history.days, today, count, network) }
    val selected = (days.lastIndex - ago).coerceAtLeast(0)
    val (day, traffic) = days[selected]
    val name = if (day == today) stringResource(R.string.remote_statistics_today) else format.fullDay(day)

    SectionTitle(stringResource(R.string.remote_statistics_by_day))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DayChoices.forEach { choice ->
            FilterChip(
                selected = choice == count,
                onClick = {
                    count = choice
                    if (ago >= choice) ago = 0
                },
                label = { Text(pluralStringResource(R.plurals.remote_statistics_days, choice, format.number(choice))) },
            )
        }
    }
    Column {
        NameAndValue(name, Modifier.semantics(mergeDescendants = true) {}) { BothWays(traffic, format) }
        DayBars(
            days = days.map { it.second },
            selected = selected,
            description = stringResource(R.string.remote_statistics_by_day),
            selectedDescription = name + ", " + format.size(traffic.total),
            onSelect = { ago = days.lastIndex - it },
            modifier = Modifier.testTag("statistics-days"),
        )
        // The slider says the day and its figure; these are only its marks.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
            val style = MaterialTheme.typography.labelSmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            if (count == 7 && !largeText()) {
                days.forEach { Text(format.weekday(it.first), Modifier.weight(1f), textAlign = TextAlign.Center, style = style, color = color, maxLines = 1) }
            } else {
                Text(format.shortDay(days.first().first), style = style, color = color)
                Text(format.shortDay(days.last().first), style = style, color = color)
            }
        }
    }
}
