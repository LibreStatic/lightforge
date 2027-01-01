package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.librestatic.lightforge.core.designsystem.GalleryChoice
import com.librestatic.lightforge.core.designsystem.GalleryConnectedChoice
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import java.time.LocalDate
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** From this width on, now and the history are side by side. */
private val TwoPanes = 700.dp

/** One part that can be looked at, as it is called in the chooser. */
internal data class StatisticsChoice(val scope: RemoteScope, val name: String?)

/**
 * What can be chosen from a server, or from all of them when [connectionId] is null: everything first, then each
 * album, and what belongs to none only when [history] has it. The names that are null are said by the screen.
 */
internal fun statisticsChoices(connectionId: String?, servers: List<RemoteProfile>, albums: List<RemoteAlbum>, history: RemoteHistory?): List<StatisticsChoice> {
    val several = connectionId == null && servers.size > 1
    return buildList {
        add(StatisticsChoice(RemoteScope(connectionId), null))
        servers.filter { connectionId == null || it.id == connectionId }.forEach { server ->
            if (several) add(StatisticsChoice(RemoteScope(server.id), server.name))
            albums.filter { it.connectionId == server.id }.forEach {
                add(StatisticsChoice(RemoteScope(server.id, it.id), if (several) server.name + " · " + it.name else it.name))
            }
        }
        if (connectionId != null) {
            val counted = history?.byAlbum.orEmpty()
            listOf(RemoteScope.NoAlbum, RemoteScope.Removed).filter { (counted[it]?.total ?: 0) > 0 }.forEach {
                add(StatisticsChoice(RemoteScope(connectionId, it), null))
            }
        }
    }
}

/**
 * The statistics over the screen that opened them. With [albumId] only of that album; without it of the whole server,
 * and without [connectionId] of all of them, with a way to choose one album. Looking starts and stops no work.
 */
@Composable
fun RemoteStatisticsDialog(
    statistics: RemoteStatistics,
    connectionId: String?,
    albumId: String?,
    servers: List<RemoteProfile>,
    albums: List<RemoteAlbum>,
    onDismiss: () -> Unit,
    today: LocalDate = LocalDate.now(),
    openHistory: Boolean = false,
) {
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.run { width.toDp() to height.toDp() } }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        val two = window.first >= TwoPanes
        Surface(
            Modifier
                .padding(vertical = 12.dp)
                .width(minOf(window.first - 24.dp, if (two) 960.dp else 480.dp))
                .heightIn(max = window.second * 0.92f)
                .testTag("statistics"),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Content(statistics, RemoteScope(connectionId, albumId), servers, albums, two, today, openHistory, onDismiss)
        }
    }
}

@Composable
private fun Content(
    statistics: RemoteStatistics,
    opened: RemoteScope,
    servers: List<RemoteProfile>,
    albums: List<RemoteAlbum>,
    two: Boolean,
    today: LocalDate,
    openHistory: Boolean,
    onDismiss: () -> Unit,
) {
    val coroutines = rememberCoroutineScope()
    var connection by rememberSaveable { mutableStateOf(opened.connectionId) }
    var album by rememberSaveable { mutableStateOf(opened.albumId) }
    var history by rememberSaveable { mutableStateOf(openHistory) }
    val scope = RemoteScope(connection, album)
    val whole by remember(statistics, opened) { statistics.history(opened) }.collectAsStateWithLifecycle(null)
    val counted by remember(statistics, scope) { statistics.history(scope) }.collectAsStateWithLifecycle(null)
    // Not by the tab: the graph would begin again each time.
    val live by remember(statistics, scope) { statistics.live(scope) }.collectAsStateWithLifecycle(RemoteLiveStatistics(network = RemoteNetworkKind.Other))
    val choices = if (opened.albumId == null) statisticsChoices(opened.connectionId, servers, albums, whole) else emptyList()

    Column(Modifier.padding(top = 16.dp)) {
        val chooser: @Composable () -> Unit = {
            if (choices.size > 2) {
                Chooser(choices, scope) {
                    connection = it.connectionId
                    album = it.albumId
                }
            }
        }
        // Wide enough, the chooser shares the line of the title.
        Header(opened, servers, albums, onDismiss, if (two) chooser else null)
        if (!two) Box(Modifier.padding(horizontal = 24.dp)) { chooser() }
        val now: @Composable ColumnScope.() -> Unit = { StatisticsNow(live, servers, albums, scope) }
        val before: @Composable ColumnScope.() -> Unit = {
            // A moment without anything is better than saying for a moment that there is nothing.
            counted?.let { StatisticsHistory(it, today) { network -> coroutines.launch { withContext(NonCancellable) { statistics.reset(network) } } } }
        }
        if (two) {
            Row {
                Pane(Modifier.weight(1f)) {
                    PaneTitle(stringResource(R.string.remote_statistics_now))
                    now()
                }
                VerticalDivider(Modifier.fillMaxHeight().padding(vertical = 16.dp))
                Pane(Modifier.weight(1f)) {
                    PaneTitle(stringResource(R.string.remote_statistics_history))
                    before()
                }
            }
        } else {
            GalleryConnectedChoice(
                listOf(
                    GalleryChoice(stringResource(R.string.remote_statistics_now), GalleryIcons.Speed),
                    GalleryChoice(stringResource(R.string.remote_statistics_history), GalleryIcons.History),
                ),
                selected = if (history) 1 else 0,
                onSelect = { history = it == 1 },
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Pane(content = if (history) before else now)
        }
    }
}

@Composable
private fun Header(opened: RemoteScope, servers: List<RemoteProfile>, albums: List<RemoteAlbum>, onDismiss: () -> Unit, chooser: (@Composable () -> Unit)?) =
    Row(Modifier.padding(start = 24.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.remote_statistics), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            val server = servers.firstOrNull { it.id == opened.connectionId }
            val of = listOfNotNull(server?.name, albums.firstOrNull { it.id == opened.albumId }?.name)
            if (of.isNotEmpty()) {
                Text(
                    of.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (chooser != null) Box(Modifier.widthIn(max = 360.dp)) { chooser() }
        IconButton(onDismiss) { Icon(GalleryIcons.Close, stringResource(R.string.remote_albums_close)) }
    }

@Composable
private fun Chooser(choices: List<StatisticsChoice>, scope: RemoteScope, onChoose: (RemoteScope) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val hint = stringResource(R.string.remote_statistics_choose)
    Box(Modifier.padding(vertical = 4.dp)) {
        val current = choiceName(choices.firstOrNull { it.scope == scope } ?: choices.first())
        OutlinedButton({ open = true }, Modifier.testTag("statistics-choose").semantics { contentDescription = "$hint: $current" }) {
            Text(current, Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(GalleryIcons.ExpandMore, null, Modifier.padding(start = 8.dp))
        }
        GalleryDropdownMenu(open, { open = false }) {
            choices.forEach { choice ->
                GalleryMenuItem(
                    text = choiceName(choice),
                    checked = choice.scope == scope,
                    radio = true,
                    onClick = {
                        open = false
                        onChoose(choice.scope)
                    },
                )
            }
        }
    }
}

@Composable
private fun choiceName(choice: StatisticsChoice): String =
    choice.name
        ?: stringResource(
            when (choice.scope.albumId) {
                RemoteScope.NoAlbum -> R.string.remote_statistics_no_album
                RemoteScope.Removed -> R.string.remote_statistics_removed
                else -> R.string.remote_statistics_all
            },
        )

@Composable
private fun PaneTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Pane(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
