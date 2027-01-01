package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GallerySectionHeader
import com.librestatic.lightforge.core.designsystem.GallerySettingRow
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySwitchSettingRow
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import java.text.NumberFormat
import kotlin.math.roundToInt

/** The settings for every server, with a row for each one to make it different. */
@Composable
fun RemoteSettingsContent(
    data: RemoteAlbumsData,
    servers: List<RemoteProfile>,
    /** Null while it is being added up. */
    use: RemoteCacheUse?,
    onBack: () -> Unit,
    onChange: ((RemoteAlbumSettings) -> RemoteAlbumSettings) -> Unit,
    onAskAllowChanges: () -> Unit,
    onCacheLimit: (Int) -> Unit,
    onClear: () -> Unit,
    onServer: (RemoteProfile) -> Unit,
    modifier: Modifier = Modifier,
    /** Whether the folders that do not say it themselves are in Photos. */
    onInPhotos: (Boolean) -> Unit = {},
    onSlowWhenHot: (Boolean) -> Unit = {},
    onSlowWhenSaving: (Boolean) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    val settings = data.settings
    SettingsPage(stringResource(R.string.remote_albums_settings), null, onBack, modifier) {
        Group(stringResource(R.string.remote_albums_settings_thumbnails)) {
            LevelsRow(settings.levels, null) { levels -> onChange { it.copy(levels = levels) } }
            ConnectionsRow(settings.connections, null) { most -> onChange { it.copy(connections = most) } }
            GallerySwitchSettingRow(
                title = stringResource(R.string.remote_slow_when_hot),
                supportingText = stringResource(R.string.remote_slow_when_hot_help),
                checked = data.slowWhenHot,
                onCheckedChange = onSlowWhenHot,
                modifier = Modifier.testTag("remote-slow-hot"),
            )
            GallerySwitchSettingRow(
                title = stringResource(R.string.remote_slow_when_saving),
                supportingText = stringResource(R.string.remote_slow_when_saving_help),
                checked = data.slowWhenSaving,
                onCheckedChange = onSlowWhenSaving,
                modifier = Modifier.testTag("remote-slow-saving"),
            )
            StorageRows(data.cacheLimitMb, use, onCacheLimit, onClear)
        }
        Group(stringResource(R.string.remote_albums_settings_network)) {
            RemoteNetwork.entries.forEach { network ->
                NetworkRows(network, settings, null) { change ->
                    onChange { it.copy(openPhotos = change.openPhotos(it), playVideos = change.playVideos(it), loadAhead = change.loadAhead(it), autoLoad = change.autoLoad(it)) }
                }
            }
        }
        Group(stringResource(R.string.remote_albums_settings_files)) {
            ReadTypesRow(settings.readTypes, null) { on -> onChange { it.copy(readTypes = on) } }
            ShowHiddenRow(settings.showHidden, null) { on -> onChange { it.copy(showHidden = on) } }
            HideEmptyFoldersRow(settings.hideEmptyFolders, null) { on -> onChange { it.copy(hideEmptyFolders = on) } }
            KeepOtherFilesRow(settings.keepOtherFiles, null) { on -> onChange { it.copy(keepOtherFiles = on) } }
        }
        Group(stringResource(R.string.remote_albums_settings_changes)) {
            AllowChangesRow(settings.allowChanges, null, onAskAllowChanges) { onChange { it.copy(allowChanges = false) } }
        }
        Group(stringResource(R.string.remote_in_photos)) {
            GallerySwitchSettingRow(
                title = stringResource(R.string.remote_in_photos_all),
                supportingText = stringResource(R.string.remote_in_photos_all_help),
                checked = data.inPhotos,
                onCheckedChange = onInPhotos,
                modifier = Modifier.testTag("remote-in-photos"),
            )
        }
        if (servers.isNotEmpty()) {
            Group(stringResource(R.string.remote_albums_settings_servers)) {
                servers.forEach { server ->
                    GallerySettingRow(
                        title = server.name,
                        supportingText =
                            stringResource(
                                if (data.overrides[server.id]?.isEmpty == false) R.string.remote_albums_own_settings
                                else R.string.remote_albums_general_settings
                            ),
                        icon = GalleryIcons.Server,
                        onClick = { onServer(server) },
                        trailing = { Icon(GalleryIcons.ChevronForward, null) },
                    )
                }
            }
        }
    }
}

/** The same settings for one server. A row says whether it follows the general ones. */
@Composable
fun RemoteServerSettingsContent(
    server: RemoteProfile,
    general: RemoteAlbumSettings,
    overrides: RemoteServerOverrides,
    /** The folders of this server that are in Collections. */
    albums: List<RemoteAlbum>,
    onBack: () -> Unit,
    onChange: ((RemoteServerOverrides) -> RemoteServerOverrides) -> Unit,
    onAskAllowChanges: () -> Unit,
    onRemoveAlbum: (RemoteAlbum) -> Unit,
    onFolders: () -> Unit,
    modifier: Modifier = Modifier,
    isInPhotos: (RemoteAlbum) -> Boolean = { true },
    onInPhotos: (RemoteAlbum, Boolean) -> Unit = { _, _ -> },
    /** The ones of which Photos has only a part, because they are too large. */
    cutInPhotos: Set<RemoteAlbum> = emptySet(),
    /** Null while it is being read. */
    statistics: RemoteHistory? = null,
    onStatistics: (() -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val settings = overrides.applyTo(general)
    SettingsPage(stringResource(R.string.remote_albums_server_settings), server.name, onBack, modifier) {
        Group(stringResource(R.string.remote_folders_manage)) { FolderRows(albums, onRemoveAlbum, onFolders) }
        onStatistics?.let {
            Group(stringResource(R.string.remote_statistics)) {
                GallerySettingRow(
                    title = stringResource(R.string.remote_statistics_title),
                    supportingText = statisticsSummary(statistics),
                    icon = GalleryIcons.Speed,
                    onClick = it,
                )
            }
        }
        if (albums.isNotEmpty()) {
            Group(stringResource(R.string.remote_in_photos)) {
                albums.forEach { album ->
                    val shown = isInPhotos(album)
                    GallerySwitchSettingRow(
                        title = album.name,
                        supportingText =
                            when {
                                !shown -> stringResource(R.string.remote_in_photos_off)
                                album in cutInPhotos ->
                                    stringResource(R.string.remote_in_photos_cut, NumberFormat.getIntegerInstance().format(RemoteLibrary.Limits().files))
                                else -> stringResource(R.string.remote_in_photos_on)
                            },
                        checked = shown,
                        onCheckedChange = { onInPhotos(album, it) },
                        modifier = Modifier.testTag("remote-in-photos-${album.name}"),
                    )
                }
            }
        }
        Group(stringResource(R.string.remote_albums_settings_thumbnails)) {
            LevelsRow(settings.levels, overrides.levels != null) { levels -> onChange { it.copy(levels = levels) } }
            ConnectionsRow(settings.connections, overrides.connections != null) { most -> onChange { it.copy(connections = most) } }
        }
        Group(stringResource(R.string.remote_albums_settings_network)) {
            val own = with(overrides) { openPhotos != null || playVideos != null || loadAhead != null || autoLoad != null }
            RemoteNetwork.entries.forEach { network ->
                NetworkRows(network, settings, own) { change ->
                    // Only what was changed stops following the general settings.
                    onChange { now ->
                        val before = now.applyTo(general)
                        now.copy(
                            openPhotos = change.openPhotos(before).takeIf { it != before.openPhotos } ?: now.openPhotos,
                            playVideos = change.playVideos(before).takeIf { it != before.playVideos } ?: now.playVideos,
                            loadAhead = change.loadAhead(before).takeIf { it != before.loadAhead } ?: now.loadAhead,
                            autoLoad = change.autoLoad(before).takeIf { it != before.autoLoad } ?: now.autoLoad,
                        )
                    }
                }
            }
        }
        Group(stringResource(R.string.remote_albums_settings_files)) {
            ReadTypesRow(settings.readTypes, overrides.readTypes != null) { on -> onChange { it.copy(readTypes = on) } }
            ShowHiddenRow(settings.showHidden, overrides.showHidden != null) { on -> onChange { it.copy(showHidden = on) } }
            HideEmptyFoldersRow(settings.hideEmptyFolders, overrides.hideEmptyFolders != null) { on -> onChange { it.copy(hideEmptyFolders = on) } }
            KeepOtherFilesRow(settings.keepOtherFiles, overrides.keepOtherFiles != null) { on -> onChange { it.copy(keepOtherFiles = on) } }
        }
        Group(stringResource(R.string.remote_albums_settings_changes)) {
            AllowChangesRow(settings.allowChanges, overrides.allowChanges != null, onAskAllowChanges) {
                onChange { it.copy(allowChanges = false) }
            }
        }
        if (!overrides.isEmpty) {
            GallerySettingRow(
                title = stringResource(R.string.remote_albums_use_general),
                supportingText = stringResource(R.string.remote_albums_use_general_help),
                icon = GalleryIcons.Undo,
                onClick = { onChange { RemoteServerOverrides() } },
            )
        }
    }
}

/** Taking a folder out of here only changes the app; the dialog that asks first says so. */
@Composable
private fun FolderRows(albums: List<RemoteAlbum>, onRemove: (RemoteAlbum) -> Unit, onFolders: () -> Unit) {
    albums.forEach { album ->
        val out = album.excluded.size
        GallerySettingRow(
            title = album.name,
            supportingText =
                listOfNotNull(
                        album.path.toString(),
                        if (out > 0) pluralStringResource(R.plurals.remote_folders_left_out_count, out, out) else null,
                    )
                    .joinToString(" · "),
            icon = GalleryIcons.Folder,
            trailing = {
                IconButton(onClick = { onRemove(album) }) {
                    Icon(GalleryIcons.Close, stringResource(R.string.remote_folders_remove, album.name))
                }
            },
            modifier = Modifier.testTag("remote-album-${album.name}"),
        )
    }
    if (albums.isEmpty()) {
        Text(
            stringResource(R.string.remote_folders_none),
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    GallerySettingRow(
        title = stringResource(R.string.remote_folders_change),
        supportingText = stringResource(R.string.remote_folders_change_help),
        icon = GalleryIcons.Plus,
        onClick = onFolders,
        trailing = { Icon(GalleryIcons.ChevronForward, null) },
        modifier = Modifier.testTag("remote-change-folders"),
    )
}

@Composable
private fun SettingsPage(title: String, subtitle: String?, onBack: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        GalleryTopAppBar(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.remote_albums_back),
        )
        Column(
            Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column {
        GallerySectionHeader(title, null, null)
        Surface(
            shape = GalleryShapes.Card,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

/** Null [custom] in the general settings, where there is nothing to follow. */
@Composable
private fun origin(custom: Boolean?): String? =
    custom?.let { stringResource(if (it) R.string.remote_albums_only_here else R.string.remote_albums_like_general) }

@Composable
private fun ConnectionsRow(most: Int, custom: Boolean?, onChange: (Int) -> Unit) {
    val automatic = most == RemoteAlbumSettings.AutomaticConnections
    val value = if (automatic) stringResource(R.string.remote_connections_automatic) else NumberFormat.getIntegerInstance().format(most)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.remote_connections), style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(value, origin(custom)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.remote_connections_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onChange(most - 1) }, enabled = !automatic) {
            Icon(GalleryIcons.Minus, stringResource(R.string.remote_connections_less))
        }
        Text(
            if (automatic) "Auto" else value,
            Modifier.testTag("remote-connections").semantics { stateDescription = value },
            style = MaterialTheme.typography.titleMedium,
        )
        IconButton(onClick = { onChange(most + 1) }, enabled = most < RemoteAlbumSettings.MostConnections) {
            Icon(GalleryIcons.Plus, stringResource(R.string.remote_connections_more))
        }
    }
}

@Composable
private fun LevelsRow(levels: Int, custom: Boolean?, onChange: (Int) -> Unit) {
    val choices = RemoteAlbumSettings.LevelChoices
    val position = choices.indexOf(levels)
    val below = levels - 1
    val value =
        when (levels) {
            RemoteAlbumSettings.NoLevelLimit -> stringResource(R.string.remote_saving_no_limit)
            1 -> stringResource(R.string.remote_albums_levels_open_only)
            else -> pluralStringResource(R.plurals.remote_albums_levels_below, below, below)
        }
    val help = if (levels == RemoteAlbumSettings.NoLevelLimit) stringResource(R.string.remote_saving_levels_help) else null
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.remote_albums_levels), style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(value, origin(custom)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (help != null) {
                Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = { onChange(choices[position - 1]) }, enabled = position > 0) {
            Icon(GalleryIcons.Minus, stringResource(R.string.remote_albums_levels_less))
        }
        Text(
            if (levels == RemoteAlbumSettings.NoLevelLimit) "∞" else levels.toString(),
            Modifier.testTag("remote-levels").semantics { stateDescription = value },
            style = MaterialTheme.typography.titleMedium,
        )
        IconButton(onClick = { onChange(choices[position + 1]) }, enabled = position < choices.lastIndex) {
            Icon(GalleryIcons.Plus, stringResource(R.string.remote_albums_levels_more))
        }
    }
}

@Composable
private fun StorageRows(limitMb: Int, use: RemoteCacheUse?, onLimit: (Int) -> Unit, onClear: () -> Unit) {
    val context = LocalContext.current
    val choices = RemoteAlbumsData.CacheLimitsMb
    val noLimit = stringResource(R.string.remote_saving_no_limit)
    fun size(megabytes: Int) =
        if (megabytes == RemoteAlbumsData.NoLimitMb) noLimit else Formatter.formatShortFileSize(context, megabytes * 1_000_000L)
    var position by remember(limitMb) {
        // One that is not in the list any more is shown at the next one, and stays as it is until it is moved.
        val at = if (limitMb == RemoteAlbumsData.NoLimitMb) choices.lastIndex else choices.indexOfFirst { it >= limitMb }
        mutableStateOf(at.coerceAtLeast(0).toFloat())
    }
    val shownLimit = choices[position.roundToInt()]
    val unlimited = shownLimit == RemoteAlbumsData.NoLimitMb
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.remote_albums_space), style = MaterialTheme.typography.bodyLarge)
        val used = use?.let { Formatter.formatShortFileSize(context, it.total) }
        Text(
            when {
                unlimited -> listOfNotNull(noLimit, used?.let { stringResource(R.string.remote_saving_used, it) }).joinToString(" · ")
                used == null -> stringResource(R.string.remote_albums_space_limit, size(shownLimit))
                else -> stringResource(R.string.remote_albums_space_used, used, size(shownLimit))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (use != null && !unlimited) {
            GalleryProgressIndicator({ (use.total / (shownLimit * 1_048_576f)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
        }
        val label = stringResource(R.string.remote_albums_space)
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onLimit(choices[position.roundToInt()]) },
            valueRange = 0f..choices.lastIndex.toFloat(),
            steps = choices.size - 2,
            modifier =
                Modifier.testTag("remote-cache-limit").semantics {
                    contentDescription = label
                    stateDescription = size(shownLimit)
                },
        )
        @Composable
        fun line(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        line(stringResource(R.string.remote_saving_floor_help))
        if (use != null) {
            Column(Modifier.testTag("remote-cache-use")) {
                RemoteSaved.entries.forEach { kind ->
                    val text =
                        when (kind) {
                            RemoteSaved.Thumbnails -> R.string.remote_saving_thumbnails
                            RemoteSaved.Originals -> R.string.remote_saving_photos
                            RemoteSaved.VideoStarts -> R.string.remote_saving_videos
                        }
                    line(stringResource(text, Formatter.formatShortFileSize(context, use.bytes[kind] ?: 0)))
                }
                line(stringResource(R.string.remote_saving_small_count, use.smallPhotos))
            }
        }
    }
    GallerySettingRow(
        title = stringResource(R.string.remote_albums_clear),
        supportingText = stringResource(R.string.remote_albums_clear_help),
        icon = GalleryIcons.Cleanup,
        enabled = use?.total != 0L,
        onClick = { asking = true },
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.remote_albums_clear_title)) },
            text = { Text(stringResource(R.string.remote_albums_clear_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        onClear()
                    }
                ) {
                    Text(stringResource(R.string.remote_albums_clear_confirm))
                }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.remote_albums_cancel)) } },
        )
    }
}

/** What changes for one kind of network, from the settings as they are at that moment. */
private class NetworkChange(
    val openPhotos: (RemoteAlbumSettings) -> RemoteNetworkUse = { it.openPhotos },
    val playVideos: (RemoteAlbumSettings) -> RemoteNetworkUse = { it.playVideos },
    val loadAhead: (RemoteAlbumSettings) -> RemoteNetworkUse = { it.loadAhead },
    val autoLoad: (RemoteAlbumSettings) -> RemoteAutoLoads = { it.autoLoad },
)

/** One kind of network: what it is used for in one line, and every choice below when it is unfolded. */
@Composable
private fun NetworkRows(network: RemoteNetwork, settings: RemoteAlbumSettings, custom: Boolean?, onChange: (NetworkChange) -> Unit) {
    val context = LocalContext.current
    var open by rememberSaveable(network) { mutableStateOf(false) }
    val load = settings.autoLoad[network]
    val now = settings.autoLoad(network)
    fun size(megabytes: Int) = Formatter.formatShortFileSize(context, megabytes * 1_000_000L)
    fun load(change: (RemoteAutoLoad) -> RemoteAutoLoad) = onChange(NetworkChange(autoLoad = { it.autoLoad.with(network, change(it.autoLoad[network])) }))
    val alone =
        listOfNotNull(
            stringResource(R.string.remote_net_sum_thumbnails).takeIf { settings.loadAhead.allowed(network) },
            stringResource(R.string.remote_net_sum_photos, size(load.maxMb)).takeIf { now.photos },
            stringResource(R.string.remote_net_sum_small).takeIf { now.small },
            stringResource(R.string.remote_net_sum_videos).takeIf { now.videos },
        )
    val summary =
        if (alone.isEmpty()) stringResource(R.string.remote_net_nothing)
        else stringResource(R.string.remote_net_by_itself, alone.joinToString(", "))
    GallerySettingRow(
        title =
            stringResource(
                when (network) {
                    RemoteNetwork.Wifi -> R.string.remote_albums_wifi
                    RemoteNetwork.Mobile -> R.string.remote_albums_mobile
                    RemoteNetwork.Roaming -> R.string.remote_net_roaming
                }
            ),
        supportingText = listOfNotNull(summary, origin(custom)).joinToString(" · "),
        onClick = { open = !open },
        trailing = { Icon(GalleryIcons.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f)) },
        modifier =
            Modifier.testTag("remote-network-${network.name}").semantics {
                if (open) collapse { open = false; true } else expand { open = true; true }
            },
    )
    if (!open) return
    @Composable
    fun switch(tag: String, title: Int, help: Int?, on: Boolean, enabled: Boolean = true, onSwitch: (Boolean) -> Unit) =
        GallerySwitchSettingRow(
            title = stringResource(title),
            checked = on,
            onCheckedChange = onSwitch,
            supportingText = help?.let { stringResource(it) },
            enabled = enabled,
            modifier = Modifier.padding(start = 8.dp).testTag("remote-$tag-${network.name}"),
        )
    val opens = settings.openPhotos.allowed(network)
    val plays = settings.playVideos.allowed(network)
    switch("open", R.string.remote_albums_open_photos, null, opens) { on -> onChange(NetworkChange(openPhotos = { it.openPhotos.with(network, on) })) }
    switch("play", R.string.remote_albums_play_videos, null, plays) { on -> onChange(NetworkChange(playVideos = { it.playVideos.with(network, on) })) }
    switch("ahead", R.string.remote_albums_load_ahead, R.string.remote_albums_load_ahead_help, settings.loadAhead.allowed(network)) { on ->
        onChange(NetworkChange(loadAhead = { it.loadAhead.with(network, on) }))
    }
    switch("photos", R.string.remote_net_photos, R.string.remote_net_photos_help, now.photos, opens) { on -> load { it.copy(photos = on) } }
    switch("small", R.string.remote_net_small, R.string.remote_net_small_help, now.small, opens) { on -> load { it.copy(small = on) } }
    switch("videos", R.string.remote_net_videos, R.string.remote_net_videos_help, now.videos, plays) { on -> load { it.copy(videos = on) } }
    var choosing by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 8.dp)) {
        GallerySettingRow(
            title = stringResource(R.string.remote_net_size),
            supportingText = size(load.maxMb),
            enabled = now.photos,
            onClick = { choosing = true },
            trailing = { Icon(GalleryIcons.ExpandMore, null) },
            modifier = Modifier.testTag("remote-size-${network.name}"),
        )
        GalleryDropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            RemoteAutoLoad.SizesMb.forEach { megabytes ->
                GalleryMenuItem(
                    text = size(megabytes),
                    checked = megabytes == load.maxMb,
                    radio = true,
                    onClick = {
                        choosing = false
                        load { it.copy(maxMb = megabytes) }
                    },
                )
            }
        }
    }
}

@Composable
private fun ReadTypesRow(on: Boolean, custom: Boolean?, onChange: (Boolean) -> Unit) {
    GallerySwitchSettingRow(
        title = stringResource(R.string.remote_albums_read_types),
        supportingText = listOfNotNull(stringResource(R.string.remote_albums_read_types_help), origin(custom)).joinToString(" "),
        checked = on,
        onCheckedChange = onChange,
        modifier = Modifier.testTag("remote-read-types"),
    )
}

@Composable
private fun KeepOtherFilesRow(on: Boolean, custom: Boolean?, onChange: (Boolean) -> Unit) {
    GallerySwitchSettingRow(
        title = stringResource(R.string.remote_other_files),
        supportingText = listOfNotNull(stringResource(R.string.remote_other_files_help), origin(custom)).joinToString(" "),
        checked = on,
        onCheckedChange = onChange,
        modifier = Modifier.testTag("remote-other-files"),
    )
}

@Composable
private fun ShowHiddenRow(on: Boolean, custom: Boolean?, onChange: (Boolean) -> Unit) {
    GallerySwitchSettingRow(
        title = stringResource(R.string.remote_hidden_show),
        supportingText = listOfNotNull(stringResource(R.string.remote_hidden_show_help), origin(custom)).joinToString(" "),
        checked = on,
        onCheckedChange = onChange,
        modifier = Modifier.testTag("remote-show-hidden"),
    )
}

@Composable
private fun HideEmptyFoldersRow(on: Boolean, custom: Boolean?, onChange: (Boolean) -> Unit) {
    GallerySwitchSettingRow(
        title = stringResource(R.string.remote_empty_folders_hide),
        supportingText = listOfNotNull(stringResource(R.string.remote_empty_folders_hide_help), origin(custom)).joinToString(" "),
        checked = on,
        onCheckedChange = onChange,
        modifier = Modifier.testTag("remote-hide-empty"),
    )
}

@Composable
private fun AllowChangesRow(allowed: Boolean, custom: Boolean?, onAsk: () -> Unit, onDisallow: () -> Unit) {
    GallerySwitchSettingRow(
        title = stringResource(R.string.remote_albums_allow_changes),
        supportingText = listOfNotNull(stringResource(R.string.remote_albums_allow_changes_help), origin(custom)).joinToString(" "),
        checked = allowed,
        onCheckedChange = { if (it) onAsk() else onDisallow() },
        modifier = Modifier.testTag("remote-allow-changes"),
    )
}
