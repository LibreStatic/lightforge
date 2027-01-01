package com.librestatic.lightforge

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.AudioListRequest
import com.librestatic.lightforge.core.data.AudioScope
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.database.audioServer
import com.librestatic.lightforge.core.designsystem.AudioGridTile
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySelectionAction
import com.librestatic.lightforge.core.designsystem.GallerySelectionBar
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.formatVideoDuration
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.lazyGridDragSelection
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileInput
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.mediastore.MediaManagementAccess
import com.librestatic.lightforge.core.preferences.AudioSettings
import com.librestatic.lightforge.feature.photos.FolderGrid
import com.librestatic.lightforge.feature.photos.FolderGridPlaces
import com.librestatic.lightforge.feature.photos.GridScrollLabels
import com.librestatic.lightforge.feature.photos.rememberGridScrollLabels
import com.librestatic.lightforge.feature.photos.rememberTimelineDensityState
import kotlinx.coroutines.launch

/** What an [AudioListPane] says and offers when it has nothing to list. */
internal sealed interface AudioListState {
    data object Loading : AudioListState
    data object NeedsAccess : AudioListState
    data object Empty : AudioListState

    /** [missesDevice]: only the audio of servers is here, because the one of the device was not allowed. */
    data class Shown(val missesDevice: Boolean) : AudioListState
}

internal fun audioListState(granted: Boolean, count: Int, loading: Boolean): AudioListState = when {
    count > 0 -> AudioListState.Shown(missesDevice = !granted)
    loading -> AudioListState.Loading
    !granted -> AudioListState.NeedsAccess
    else -> AudioListState.Empty
}

/**
 * The audio of [request], in the same grid as the photos of the place it is in. The first time it asks for the
 * permission by itself; after that, only when the person asks for it. Tapping a file plays it.
 */
@Composable
internal fun AudioListPane(
    gallery: GalleryViewModel,
    request: AudioListRequest,
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    /** The way out of an empty list. */
    onShowEverything: () -> Unit,
    /** Goes away with the files, as the header of an album does. */
    header: (@Composable (edge: Dp) -> Unit)? = null,
) {
    val model = viewModel<AudioListViewModel>()
    val settings by gallery.gallerySettings.collectAsStateWithLifecycle()
    val access = rememberAudioAccess(gallery.permissions, gallery::onPermissionRequestResult)
    LaunchedEffect(access) { if (!access.granted && access.neverAsked) access.request() }
    LaunchedEffect(request) { model.enter(request) }
    val items = remember(model, request) { model.pages(request) }.collectAsLazyPagingItems()
    val selected by model.selected.collectAsStateWithLifecycle()
    BackHandler(selected.isNotEmpty(), model::clearSelection)
    Box(modifier.fillMaxSize()) {
        when (val state = audioListState(access.granted, items.itemCount, items.loadState.refresh is LoadState.Loading)) {
            is AudioListState.Shown -> AudioGrid(
                items, request.order, model, selected, settings.audio, gridState, topPadding,
                header = header,
                onAllow = access.request.takeIf { state.missesDevice && request.scope == AudioScope.Everything },
            )
            else -> Column(Modifier.fillMaxSize().padding(top = topPadding)) {
                header?.invoke(GallerySpacing.Lg)
                AudioListMessage(state, access.request, onShowEverything, Modifier.weight(1f).fillMaxWidth())
            }
        }
        if (selected.isNotEmpty()) {
            AudioSelectionBar(
                gallery, model, selected, onSelectAll = model::selectAll,
                Modifier.align(Alignment.BottomCenter).padding(bottom = galleryBottomContentPadding(16.dp)),
            )
        }
    }
}

@Composable
internal fun AudioListMessage(state: AudioListState, onAllow: () -> Unit, onShowEverything: () -> Unit, modifier: Modifier = Modifier) {
    when (state) {
        AudioListState.NeedsAccess -> GalleryEmptyState(
            title = stringResource(R.string.audio_list_access_title),
            body = stringResource(R.string.audio_list_access_body),
            icon = GalleryIcons.Music,
            actionLabel = stringResource(R.string.audio_list_access_action),
            onAction = onAllow,
            hero = true,
            modifier = modifier.testTag("audio-needs-access"),
        )
        AudioListState.Empty -> GalleryEmptyState(
            title = stringResource(R.string.audio_list_empty_title),
            body = stringResource(R.string.audio_list_empty_body),
            icon = GalleryIcons.Music,
            actionLabel = stringResource(R.string.audio_list_empty_action),
            onAction = onShowEverything,
            hero = true,
            modifier = modifier.testTag("audio-empty"),
        )
        else -> Box(modifier)
    }
}

@Composable
private fun AudioGrid(
    items: LazyPagingItems<AudioItemEntity>,
    order: MediaOrder,
    model: AudioListViewModel,
    selected: Map<String, AudioItemEntity>,
    settings: AudioSettings,
    gridState: LazyGridState,
    topPadding: Dp,
    header: (@Composable (edge: Dp) -> Unit)?,
    onAllow: (() -> Unit)?,
) {
    val places = remember { FolderGridPlaces() }
    val labels = rememberGridScrollLabels()
    FolderGrid(
        gridState = gridState,
        densityState = rememberTimelineDensityState(),
        tileCount = items.itemCount,
        tag = "audio-grid",
        places = places,
        narrowWhenFew = false,
        topPadding = topPadding,
        gridModifier = Modifier.lazyGridDragSelection(
            dragOutAvailable = false,
            state = gridState,
            // A file of a server cannot be selected.
            itemAtIndex = { index ->
                places.mediaAt(index).takeIf { it in 0 until items.itemCount }?.let(items::peek)?.takeIf { audioServer(it.volumeName) == null }
            },
            itemKey = { it.audioId },
            isSelected = { it.audioId in selected },
            onSelectionChange = model::select,
        ),
        scrollLabel = { index ->
            index.takeIf { it in 0 until items.itemCount }?.let(items::peek)?.let { item ->
                labels.of(item, order)
            }
        },
    ) {
        if (header != null) line("audio-header") { header(layout.headerInset) }
        if (onAllow != null) line("audio-access") { AudioAccessLine(stringResource(R.string.audio_list_only_servers), onAllow, inset) }
        tiles(items.itemCount, key = items.itemKey { it.audioId }, media = true) { index ->
            val item = items[index]
            if (item == null) MediaGridTilePlaceholder()
            else AudioTile(item, model, tileEdgePx, item.audioId in selected, selected.isNotEmpty()) { model.play(item, settings) }
        }
    }
}

internal fun GridScrollLabels.of(item: AudioItemEntity, order: MediaOrder): String? = when (order) {
    MediaOrder.DateTaken -> date(item.timelineSortMillis)
    MediaOrder.DateModified -> date(item.dateModifiedSeconds * 1_000)
    MediaOrder.Size -> size(item.sizeBytes)
    MediaOrder.Name, MediaOrder.NameExact -> name(item.displayName.orEmpty())
    MediaOrder.Path -> item.bucketDisplayName
    MediaOrder.Random -> null
}

@Composable
internal fun AudioAccessLine(text: String, onAllow: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(GallerySpacing.Sm), Alignment.CenterVertically) {
        Text(
            text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onAllow, Modifier.testTag("audio-allow")) { Text(stringResource(R.string.audio_list_access_action)) }
    }
}

/** A file of the device or of a server. The ones of a server play, and there is nothing else to do with them here. */
@Composable
internal fun AudioTile(
    item: AudioItemEntity,
    model: AudioListViewModel,
    edgePx: Int,
    selected: Boolean,
    selecting: Boolean,
    modifier: Modifier = Modifier,
    /** Where the grid itself does not select by dragging. */
    longPressSelects: Boolean = false,
    selectable: Boolean = true,
    onPlay: () -> Unit,
) {
    val cover by produceState(model.knownCover(item), item, edgePx) { value = model.cover(item, edgePx) ?: value }
    val duration = item.durationMillis.takeIf { it > 0 } ?: cover?.durationMillis ?: 0
    val name = item.displayName.orEmpty()
    val onDevice = audioServer(item.volumeName) == null
    val date = mediaTileDate(item.timelineSortMillis)
    val description = listOfNotNull(
        stringResource(R.string.audio_list_filter), name, if (duration > 0) formatVideoDuration(duration) else null, date,
        if (onDevice) null else stringResource(R.string.audio_list_on_server),
    ).joinToString(", ")
    val toggle = { if (onDevice && selectable) model.select(item, !selected) }
    AudioGridTile(
        name = name,
        durationMillis = duration,
        supportingText = date,
        selected = selected,
        selecting = selecting && onDevice,
        onServer = !onDevice,
        cover = cover?.image?.let { image ->
            { Image(remember(image) { image.asImageBitmap() }, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
        },
        modifier = modifier
            .testTag("audio-tile-$name")
            .then(
                if (longPressSelects) Modifier.combinedClickable(onLongClick = toggle, onClick = { if (selecting) toggle() else onPlay() })
                else Modifier.mediaTileInput(
                    remember { MutableInteractionSource() },
                    onClick = { keys -> if (selecting || keys.toggle && onDevice && selectable) toggle() else onPlay() },
                    onSecondaryClick = { toggle() },
                ),
            )
            .mediaTileSemantics(description, selected, selecting && onDevice, onOpen = onPlay, onToggleSelection = toggle),
    )
}

/** What can be done with audio files of the device. Nothing that is about photos is here. */
@Composable
internal fun AudioSelectionBar(
    gallery: GalleryViewModel,
    model: AudioListViewModel,
    selected: Map<String, AudioItemEntity>,
    onSelectAll: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by gallery.gallerySettings.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf<List<android.app.PendingIntent>>(emptyList()) }
    var ask: () -> Unit = {}
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        left = if (result.resultCode == Activity.RESULT_OK) left.drop(1) else emptyList()
        if (result.resultCode == Activity.RESULT_OK && left.isEmpty()) model.clearSelection()
        // Reads the audio again, which also takes what is gone out of what plays.
        gallery.onPermissionRequestResult()
        if (left.isNotEmpty()) ask()
    }
    ask = { left.firstOrNull()?.let { launcher.launch(IntentSenderRequest.Builder(it).build()) } }
    val delete: () -> Unit = {
        scope.launch {
            val requests = model.deleteRequests()
            if (requests == null) Toast.makeText(context, R.string.audio_list_delete_failed, Toast.LENGTH_LONG).show()
            else {
                left = requests
                ask()
            }
        }
    }
    GallerySelectionBar(
        count = selected.size.toLong(),
        onClear = model::clearSelection,
        modifier = modifier.testTag("audio-selection"),
        actions = listOf(
            GallerySelectionAction(stringResource(R.string.audio_list_share), GalleryIcons.Share, { context.shareAudio(selected.values) }, testTag = "audio-share"),
            GallerySelectionAction(
                stringResource(R.string.audio_list_delete), GalleryIcons.Trash,
                {
                    context.runBehindDestructiveLock(settings.security.destructiveActionLockEnabled) {
                        // An app that manages media deletes at once: Android does not ask then, so the app does.
                        if (MediaManagementAccess.canManageMedia(context)) confirming = true else delete()
                    }
                },
                testTag = "audio-delete",
            ),
            GallerySelectionAction(stringResource(R.string.audio_list_select_all), GalleryIcons.SelectAll, onSelectAll, inline = false),
        ),
    )
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(pluralStringResource(R.plurals.audio_list_delete_title, selected.size, selected.size)) },
            text = { Text(stringResource(R.string.audio_list_delete_body)) },
            confirmButton = {
                TextButton({ confirming = false; delete() }, Modifier.testTag("audio-delete-confirm")) { Text(stringResource(R.string.audio_list_delete)) }
            },
            dismissButton = { TextButton({ confirming = false }) { Text(stringResource(R.string.audio_list_cancel)) } },
        )
    }
}

private fun Context.shareAudio(items: Collection<AudioItemEntity>) {
    if (items.size > AudioShareLimit) {
        Toast.makeText(this, R.string.selection_share_limit, Toast.LENGTH_LONG).show()
        return
    }
    startActivity(Intent.createChooser(audioShareIntent(items) ?: return, null))
}
