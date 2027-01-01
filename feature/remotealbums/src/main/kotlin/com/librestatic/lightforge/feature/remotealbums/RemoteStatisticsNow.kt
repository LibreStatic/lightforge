package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.text
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.remotestorage.RemoteProfile

/** More than these say nothing at a glance, and there may be hundreds. */
private const val MostFolders = 30

/** Past this size of text the two speeds go one under the other. */
private const val VeryLargeText = 1.5f

/** From this size of text on, what fits in one line is given two. */
private const val LargeText = 1.3f

@Composable
internal fun largeText() = LocalDensity.current.fontScale > LargeText

/** What goes on at this moment. Nothing here is announced by itself: it changes twice a second. */
@Composable
internal fun ColumnScope.StatisticsNow(live: RemoteLiveStatistics, servers: List<RemoteProfile>, albums: List<RemoteAlbum>, scope: RemoteScope) {
    val format = rememberStatisticsFormat()
    val down = @Composable { modifier: Modifier ->
        SpeedCard(GalleryIcons.OrderDown, MaterialTheme.colorScheme.primary, stringResource(R.string.remote_statistics_download), speedText(format, live.speed.received), modifier)
    }
    val up = @Composable { modifier: Modifier ->
        SpeedCard(GalleryIcons.OrderUp, MaterialTheme.colorScheme.tertiary, stringResource(R.string.remote_statistics_upload), speedText(format, live.speed.sent), modifier)
    }
    // With very large text the figure and its unit do not fit in half the width.
    if (LocalDensity.current.fontScale > VeryLargeText) {
        down(Modifier.fillMaxWidth())
        up(Modifier.fillMaxWidth())
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            down(Modifier.weight(1f).fillMaxHeight())
            up(Modifier.weight(1f).fillMaxHeight())
        }
    }
    if (live.network == null) Notice(GalleryIcons.CloudOff, stringResource(R.string.remote_statistics_offline))
    live.slowed?.let {
        Notice(GalleryIcons.Info, stringResource(if (it == RemoteSlowed.Hot) R.string.remote_statistics_hot else R.string.remote_statistics_saving_battery))
    }
    LastMinute(live.recent, format)
    SinceOpened(live, format)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.remote_statistics_folders)) }
        if (live.work.any { it.now > 0 }) {
            Box(Modifier.padding(bottom = 7.dp).size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            Text(stringResource(R.string.remote_statistics_live), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (live.work.isEmpty()) {
        Text(stringResource(R.string.remote_statistics_nothing), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.remote_statistics_nothing_help),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Work(groupWork(live.work, servers, albums), servers, albums, scope, format)
    }
}

@Composable
private fun SpeedCard(icon: ImageVector, color: Color, name: String, speed: String, modifier: Modifier) =
    Surface(modifier, shape = GalleryShapes.Card, color = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(12.dp).semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, null, Modifier.size(18.dp), tint = color)
                Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(speed, style = MaterialTheme.typography.titleLarge)
        }
    }

@Composable
private fun Notice(icon: ImageVector, text: String) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }

@Composable
private fun LastMinute(recent: List<RemoteTraffic>, format: StatisticsFormat) {
    val received = recent.maxOfOrNull { it.received } ?: 0
    val sent = recent.maxOfOrNull { it.sent } ?: 0
    val top = niceTop(maxOf(received, sent))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.remote_statistics_last_minute), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            // The top of the graph: without the picture it says nothing, and the description has the figures.
            Text(speedText(format, top), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SpeedGraph(recent, top, stringResource(R.string.remote_statistics_graph, speedText(format, received), speedText(format, sent)))
        // The graph already says it all to a screen reader.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
            val style = MaterialTheme.typography.labelSmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Text(stringResource(R.string.remote_statistics_graph_start), style = style, color = color)
            Text(stringResource(R.string.remote_statistics_now), style = style, color = color)
        }
    }
}

@Composable
private fun SinceOpened(live: RemoteLiveStatistics, format: StatisticsFormat) {
    val connected =
        listOfNotNull(
            live.network?.let { stringResource(it.label) },
            if (live.connections > 0) pluralStringResource(R.plurals.remote_statistics_connections, live.connections, format.number(live.connections)) else null,
        )
    Column {
        // One thing to hear: what the figure is of, the figure, and each way.
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(stringResource(R.string.remote_statistics_since_opened), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(format.size(live.sinceOpened.total), style = MaterialTheme.typography.headlineSmall)
            BothWays(live.sinceOpened, format)
        }
        if (connected.isNotEmpty()) {
            Text(connected.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Work(groups: List<WorkAlbum>, servers: List<RemoteProfile>, albums: List<RemoteAlbum>, scope: RemoteScope, format: StatisticsFormat) {
    val folders = groups.sumOf { it.folders.size }
    var left = MostFolders
    groups.forEach { group ->
        if (left <= 0) return@forEach
        val album = albums.firstOrNull { it.id == group.albumId }
        // The one that is being looked at is already in the title.
        if (scope.albumId == null) {
            val name = album?.name ?: stringResource(R.string.remote_statistics_no_album)
            val server = if (scope.connectionId == null) servers.firstOrNull { it.id == group.connectionId }?.name else null
            Text(
                listOfNotNull(server, name).joinToString(" · "),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        group.folders.take(left).forEach { FolderWork(it, album, format) }
        left -= group.folders.size
    }
    if (folders > MostFolders) {
        val more = folders - MostFolders
        Text(
            pluralStringResource(R.plurals.remote_statistics_more, more, format.number(more)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FolderWork(folder: WorkFolder, album: RemoteAlbum?, format: StatisticsFormat) =
    Column(Modifier.fillMaxWidth().testTag("statistics-folder"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        folder.folder?.let { path ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(GalleryIcons.Folder, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                // The end of a long path says more than its beginning.
                Text(
                    path.below(album).ifEmpty { stringResource(R.string.remote_statistics_main_folder) },
                    Modifier.semantics { contentDescription = path.toString() },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        folder.work.forEach { ActivityRow(it, format) }
    }

@Composable
private fun ActivityRow(work: RemoteWork, format: StatisticsFormat) {
    val done = work.done
    val total = work.total
    val count =
        when {
            done != null && total != null -> stringResource(R.string.remote_statistics_count, format.number(done), format.number(total))
            done != null -> format.number(done)
            work.now > 1 -> stringResource(R.string.remote_statistics_at_once, format.number(work.now))
            else -> null
        }
    Row(
        Modifier.fillMaxWidth().padding(start = 28.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(work.activity.icon, null, Modifier.padding(top = 1.dp).size(18.dp), tint = activityColor(work.activity))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NameAndValue(stringResource(work.activity.nowLabel)) {
                count?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (done != null && total != null && total > 0) {
                LinearProgressIndicator(
                    progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    drawStopIndicator = {},
                )
            }
            work.waiting?.let { reason ->
                val wrong = reason == RemoteWaiting.NotAnswering
                Text(
                    stringResource(reason.label),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** In one line, or the value under the name when both do not fit, so that no word is ever cut in two. */
@Composable
internal fun NameAndValue(name: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) =
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        value()
    }

/** What was received and what was sent, each with its arrow. */
@Composable
internal fun BothWays(traffic: RemoteTraffic, format: StatisticsFormat) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OneWay(GalleryIcons.OrderDown, MaterialTheme.colorScheme.primary, stringResource(R.string.remote_statistics_received), format.size(traffic.received))
        OneWay(GalleryIcons.OrderUp, MaterialTheme.colorScheme.tertiary, stringResource(R.string.remote_statistics_sent), format.size(traffic.sent))
    }

@Composable
private fun OneWay(icon: ImageVector, color: Color, name: String, size: String) =
    // The way and the size are heard together. As text: a description would take the place of the figures around it.
    Row(
        Modifier.clearAndSetSemantics { text = AnnotatedString("$name $size") },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = color)
        Text(size, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }

@Composable
internal fun SectionTitle(text: String) =
    Text(text, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
