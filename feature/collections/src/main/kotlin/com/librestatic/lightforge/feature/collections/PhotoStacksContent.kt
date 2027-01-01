package com.librestatic.lightforge.feature.collections

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.*
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorRow
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorState
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaTileFrame
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.mediaTileShape
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.wholePictureRatio
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider

private fun MediaKey.stackKey() = "$volumeName:$mediaStoreId"

@OptIn(ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PhotoStacksContent(
    repository: GalleryPhotoStackRepository,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
    onAnalysis: () -> Unit,
    initialStackId: String? = null,
    /** Null hides the burst switch; otherwise it shows "Group bursts automatically" with this state. */
    groupBursts: Boolean? = null,
    onGroupBurstsChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    /** Shows a saved stack in the viewer; null opens it on this screen. */
    onOpenStack: ((String) -> Unit)? = null,
) {
    var stackId by rememberSaveable { mutableStateOf(initialStackId) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<PhotoStackPreview?>(null) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var confirmDissolve by remember { mutableStateOf(false) }
    // The stack whose menu in the list asked for a new name or to be taken apart.
    var menuStack by remember { mutableStateOf<PhotoStackEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val saved = remember(repository) { repository.saved() }.collectAsLazyPagingItems()
    val suggestions = remember(repository) { repository.suggestions() }.collectAsLazyPagingItems()
    val separated = remember(repository) { repository.separated() }.collectAsLazyPagingItems()
    val stack by
        produceState<PhotoStackEntity?>(null, repository, stackId) {
            value = null
            stackId?.let { repository.observe(it).collect { row -> value = row } }
        }
    val members by
        produceState<List<PhotoStackPhoto>>(emptyList(), repository, stackId) {
            value = emptyList()
            stackId?.let { repository.members(it).collect { rows -> value = rows } }
        }
    fun home() {
        stackId = null
        preview = null
        selectedKey = null
        comparing = false
        renaming = false
        menuStack = null
        error = null
    }
    fun endComparison() {
        // With the viewer in charge of single stacks, comparing is all this screen does with one.
        if (onOpenStack != null && preview == null) home() else comparing = false
    }
    fun back() {
        if (comparing) endComparison()
        else if (stackId != null || preview != null) home() else onBack()
    }
    BackHandler { back() }
    fun mutate(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: PhotoStackChanged) {
                error = R.string.stacks_changed
            } catch (_: Exception) {
                error = R.string.stacks_error
            } finally {
                busy = false
            }
        }
    }
    val photos = preview?.photos ?: if (stack == null) emptyList() else members
    val cover =
        photos.firstOrNull { photo ->
            if (preview != null)
                photo.media.volumeName == preview!!.suggestion.recommendedVolumeName &&
                    photo.media.mediaStoreId == preview!!.suggestion.recommendedMediaStoreId
            else
                photo.media.volumeName == stack?.coverVolumeName &&
                    photo.media.mediaStoreId == stack?.coverMediaStoreId
        } ?: photos.firstOrNull()
    val selected = photos.firstOrNull { it.key().stackKey() == selectedKey } ?: cover
    LaunchedEffect(comparing) { if (comparing) listState.animateScrollToItem(1) }
    val editedStack = menuStack ?: stack
    if (renaming && editedStack != null) {
        val current = editedStack
        AlertDialog(
            onDismissRequest = { renaming = false; menuStack = null },
            title = { Text(stringResource(R.string.stacks_rename)) },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text(stringResource(R.string.stacks_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stack-rename-field"),
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("stack-rename-save"),
                    enabled = !busy,
                    onClick = {
                        mutate {
                            repository.rename(current.stackId, current.revision, title)
                            renaming = false
                            menuStack = null
                        }
                    },
                ) {
                    Text(stringResource(R.string.stacks_save_name))
                }
            },
            dismissButton = {
                TextButton(onClick = { renaming = false; menuStack = null }) {
                    Text(stringResource(R.string.stacks_cancel))
                }
            },
        )
    }
    if (confirmDissolve && editedStack != null) {
        val current = editedStack
        AlertDialog(
            onDismissRequest = { confirmDissolve = false; menuStack = null },
            title = { Text(stringResource(R.string.stacks_unstack)) },
            text = { Text(stringResource(R.string.stacks_unstack_hint)) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("stack-confirm-unstack"),
                    enabled = !busy,
                    onClick = {
                        confirmDissolve = false
                        mutate {
                            repository.dissolve(current.stackId, current.revision)
                            home()
                        }
                    },
                ) {
                    Text(stringResource(R.string.stacks_unstack))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDissolve = false; menuStack = null }) {
                    Text(stringResource(R.string.stacks_cancel))
                }
            },
        )
    }
    val home = stackId == null && preview == null
    val load =
        when (tab) {
            1 -> suggestions.loadState
            2 -> separated.loadState
            else -> saved.loadState
        }
    val count =
        when (tab) {
            1 -> suggestions.itemCount
            2 -> separated.itemCount
            else -> saved.itemCount
        }
    val retry: () -> Unit = {
        when (tab) {
            1 -> suggestions.retry()
            2 -> separated.retry()
            else -> saved.retry()
        }
    }
    Scaffold(
        topBar = {
            GalleryTopAppBar(
                title = stringResource(R.string.stacks_title),
                subtitle = stringResource(R.string.stacks_local),
                onBack = { if (!busy) back() },
                navigationContentDescription = stringResource(R.string.stacks_back),
                windowInsets = WindowInsets(0, 0, 0, 0),
                actions = {
                    if (!home && selected != null && cover != null) {
                        IconButton(
                            enabled = photos.size >= 2,
                            onClick = {
                                if (comparing) endComparison() else comparing = true
                                zoom = 1f
                            },
                            modifier = Modifier.testTag("stack-compare"),
                        ) {
                            Icon(
                                GalleryIcons.SwapHoriz,
                                contentDescription = stringResource(R.string.stacks_compare),
                            )
                        }
                        val current = stack
                        if (current != null) {
                            var menuOpen by remember { mutableStateOf(false) }
                            Box {
                                IconButton(
                                    onClick = { menuOpen = true },
                                    modifier = Modifier.testTag("stack-menu"),
                                ) {
                                    Icon(
                                        GalleryIcons.More,
                                        contentDescription = stringResource(R.string.stacks_more),
                                    )
                                }
                                GalleryDropdownMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                ) {
                                    GalleryMenuItem(
                                        text = stringResource(R.string.stacks_separate),
                                        onClick = {
                                            menuOpen = false
                                            mutate {
                                                val remains =
                                                    repository.separate(
                                                        current.stackId,
                                                        current.revision,
                                                        selected.key(),
                                                    )
                                                selectedKey = null
                                                comparing = false
                                                if (!remains) home()
                                            }
                                        },
                                        icon = GalleryIcons.Layers,
                                        enabled = !busy,
                                        testTag = "stack-separate",
                                    )
                                    GalleryMenuItem(
                                        text = stringResource(R.string.stacks_rename),
                                        onClick = {
                                            menuOpen = false
                                            title = current.title.orEmpty()
                                            renaming = true
                                        },
                                        icon = GalleryIcons.Rename,
                                        testTag = "stack-rename",
                                    )
                                    GalleryMenuDivider()
                                    GalleryMenuItem(
                                        text = stringResource(R.string.stacks_unstack),
                                        onClick = {
                                            menuOpen = false
                                            confirmDissolve = true
                                        },
                                        icon = GalleryIcons.LinkOff,
                                        enabled = !busy,
                                        destructive = true,
                                        testTag = "stack-unstack",
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = modifier.testTag("photo-stacks-screen").semantics { testTagsAsResourceId = true },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
        if (home)
            Column(
                Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                            R.string.stacks_saved,
                            R.string.stacks_suggested,
                            R.string.stacks_separated,
                        )
                        .forEachIndexed { index, label ->
                            FilterChip(
                                selected = tab == index,
                                onClick = {
                                    tab = index
                                    error = null
                                },
                                label = { Text(stringResource(label)) },
                            )
                        }
                }
                Text(
                    stringResource(
                        if (tab == 1) R.string.stacks_suggestions_hint
                        else if (tab == 2) R.string.stacks_separated_hint
                        else R.string.stacks_create_hint
                    )
                )
                if (tab == 0 && groupBursts != null)
                    Row(
                        Modifier.fillMaxWidth().toggleable(
                            value = groupBursts,
                            role = androidx.compose.ui.semantics.Role.Switch,
                            onValueChange = onGroupBurstsChange,
                        ).testTag("group-bursts-toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.stacks_group_bursts), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.stacks_group_bursts_body), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = groupBursts, onCheckedChange = null)
                    }
                if (tab == 1)
                    TextButton(onClick = onAnalysis, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.stacks_analysis))
                    }
            }
        if (home && load.refresh is LoadState.Error && count == 0)
            GalleryLoadErrorState(retry, Modifier.weight(1f).fillMaxWidth().testTag("photo-stacks-error"))
        else if (home && load.refresh is LoadState.NotLoading && count == 0)
            GalleryEmptyState(
                title = stringResource(R.string.stacks_empty),
                body = stringResource(R.string.stacks_empty_body),
                icon = GalleryIcons.Layers,
                hero = true,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        else if (stackId != null && preview == null && stack == null)
            GalleryEmptyState(
                title = stringResource(R.string.stacks_missing_title),
                body = stringResource(R.string.stacks_unavailable),
                icon = GalleryIcons.Layers,
                actionLabel = stringResource(R.string.stacks_saved),
                onAction = { home() },
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("photo-stacks-missing"),
            )
        else
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag("photo-stacks-list"),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (home) {
                if (load.refresh is LoadState.Loading && count == 0) item { GalleryIndeterminateProgressIndicator() }
                if (load.append is LoadState.Error) item { GalleryLoadErrorRow(retry) }
                when (tab) {
                    0 ->
                        items(saved.itemCount, key = saved.itemKey { it.stack.stackId }) { index ->
                            saved[index]?.let { row ->
                                Card(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            if (onOpenStack != null) onOpenStack(row.stack.stackId)
                                            else {
                                                stackId = row.stack.stackId
                                                selectedKey = null
                                            }
                                        }
                                        .testTag("saved-stack-${row.stack.stackId}")
                                ) {
                                    Row(
                                        Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val key =
                                            row.displayCoverVolumeName?.let { v ->
                                                row.displayCoverMediaStoreId?.let {
                                                    MediaKey(v, it)
                                                }
                                            }
                                        StackImage(
                                            key,
                                            row.displayCoverGeneration ?: 0,
                                            thumbnailLoader,
                                            Modifier.size(72.dp),
                                            160,
                                        )
                                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                            Text(
                                                row.stack.title
                                                    ?: stringResource(
                                                        R.string.stacks_default_title
                                                    ),
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                stringResource(
                                                    R.string.stacks_available,
                                                    row.availableCount,
                                                    row.totalCount,
                                                )
                                            )
                                            if (row.stack.origin == PhotoStackOriginBurst)
                                                Text(
                                                    stringResource(R.string.stacks_burst),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                        }
                                        if (onOpenStack != null)
                                            SavedStackMenu(
                                                stackId = row.stack.stackId,
                                                canCompare = row.availableCount >= 2,
                                                enabled = !busy,
                                                onCompare = {
                                                    renaming = false
                                                    menuStack = null
                                                    selectedKey = null
                                                    zoom = 1f
                                                    stackId = row.stack.stackId
                                                    comparing = true
                                                },
                                                onRename = {
                                                    title = row.stack.title.orEmpty()
                                                    menuStack = row.stack
                                                    renaming = true
                                                },
                                                onUnstack = {
                                                    menuStack = row.stack
                                                    confirmDissolve = true
                                                },
                                            )
                                    }
                                }
                            }
                        }
                    1 ->
                        items(
                            suggestions.itemCount,
                            key = suggestions.itemKey { "${it.clusterId}:${it.algorithmVersion}" },
                        ) { index ->
                            suggestions[index]?.let { row ->
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text(
                                            stringResource(
                                                R.string.stacks_suggestion_count,
                                                row.memberCount,
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Button(
                                            enabled = !busy,
                                            onClick = {
                                                mutate {
                                                    preview = repository.preview(row)
                                                    selectedKey = null
                                                }
                                            },
                                            modifier =
                                                Modifier.fillMaxWidth()
                                                    .testTag("review-stack-${row.clusterId}"),
                                        ) {
                                            Text(stringResource(R.string.stacks_review))
                                        }
                                    }
                                }
                            }
                        }
                    else ->
                        items(
                            separated.itemCount,
                            key = separated.itemKey { "${it.volumeName}:${it.mediaStoreId}" },
                        ) { index ->
                            separated[index]?.let { row ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(
                                            row.displayName ?: stringResource(R.string.stacks_photo)
                                        )
                                        TextButton(
                                            enabled = !busy,
                                            onClick = {
                                                mutate {
                                                    repository.allowSuggestion(
                                                        MediaKey(row.volumeName, row.mediaStoreId)
                                                    )
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.stacks_allow))
                                        }
                                    }
                                }
                            }
                        }
                }
                if (load.append is LoadState.Loading) item { GalleryIndeterminateProgressIndicator() }
            } else {
                item {
                    Text(
                        stack?.title
                            ?: stringResource(
                                if (preview != null) R.string.stacks_suggested
                                else R.string.stacks_default_title
                            ),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (selected == null) Text(stringResource(R.string.stacks_unavailable))
                }
                if (selected != null && cover != null) {
                    if (comparing && photos.size >= 2)
                        item {
                            val other =
                                selected.takeIf { it.key() != cover.key() }
                                    ?: photos.first { it.key() != cover.key() }
                            BoxWithConstraints(
                                Modifier.fillMaxWidth().testTag("stack-comparison")
                            ) {
                                if (maxWidth >= 600.dp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        StackComparison(
                                            cover,
                                            thumbnailLoader,
                                            zoom,
                                            R.string.stacks_cover,
                                            Modifier.weight(1f),
                                        )
                                        StackComparison(
                                            other,
                                            thumbnailLoader,
                                            zoom,
                                            R.string.stacks_selected,
                                            Modifier.weight(1f),
                                        )
                                    }
                                else
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        StackComparison(
                                            cover,
                                            thumbnailLoader,
                                            zoom,
                                            R.string.stacks_cover,
                                            Modifier.fillMaxWidth(),
                                        )
                                        StackComparison(
                                            other,
                                            thumbnailLoader,
                                            zoom,
                                            R.string.stacks_selected,
                                            Modifier.fillMaxWidth(),
                                        )
                                    }
                            }
                            val zoomLabel =
                                stringResource(R.string.stacks_zoom, (zoom * 100).toInt())
                            Text(zoomLabel)
                            Slider(
                                value = zoom,
                                onValueChange = { zoom = it },
                                valueRange = 1f..3f,
                                modifier =
                                    Modifier.testTag("stack-compare-zoom").semantics {
                                        contentDescription = zoomLabel
                                    },
                            )
                            TextButton(
                                onClick = { endComparison() },
                                modifier = Modifier.fillMaxWidth().testTag("stack-close-compare"),
                            ) {
                                Text(stringResource(R.string.stacks_close_compare))
                            }
                        }
                    else
                        item {
                            StackImage(
                                selected.key(),
                                selected.media.generationModified,
                                thumbnailLoader,
                                Modifier.fillMaxWidth().height(280.dp).testTag("stack-hero"),
                                1024,
                            )
                            Text(
                                selected.media.displayName ?: stringResource(R.string.stacks_photo)
                            )
                            Text(
                                stringResource(
                                    if (selected.key() == cover.key()) R.string.stacks_cover
                                    else R.string.stacks_selected
                                ),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                stringResource(
                                    R.string.stacks_dimensions,
                                    selected.media.width,
                                    selected.media.height,
                                    selected.media.mimeType ?: "",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            selected.detailScore
                                ?.takeIf { it.isFinite() }
                                ?.let { score ->
                                    Text(
                                        stringResource(R.string.stacks_detail_score, score),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                        }
                    item {
                        val tiles = LocalThumbnailTileSettings.current
                        LazyRow(
                            horizontalArrangement =
                                Arrangement.spacedBy(if (tiles.showDetails) 8.dp else tiles.gap),
                            modifier = Modifier.testTag("stack-filmstrip"),
                        ) {
                            items(photos, key = { it.key().stackKey() }) { photo ->
                                val active = photo.key() == selected.key()
                                val name =
                                    photo.media.displayName ?: stringResource(R.string.stacks_photo)
                                val press = rememberMediaTilePress()
                                var shape by remember(photo.key()) { mutableStateOf<Bitmap?>(null) }
                                val ratio = wholePictureRatio(shape)
                                MediaTileFrame(
                                    title = name,
                                    pictureRatio = ratio,
                                    press = press,
                                    supportingLines = 0,
                                    modifier =
                                        Modifier.width(100.dp)
                                            .testTag("stack-photo-${photo.key().stackKey()}")
                                            .clearAndSetSemantics {
                                                this.selected = active
                                                contentDescription = name
                                                role = Role.Button
                                                onClick { selectedKey = photo.key().stackKey(); true }
                                            }
                                            .clickable(press.source, press.indication) { selectedKey = photo.key().stackKey() },
                                ) {
                                    StackImage(
                                        photo.key(),
                                        photo.media.generationModified,
                                        thumbnailLoader,
                                        Modifier.fillMaxSize(),
                                        256,
                                        contentScale = if (tiles.cropToFill) ContentScale.Crop else ContentScale.Fit,
                                        plate = ratio == null,
                                        onPicture = { shape = it },
                                    )
                                    // Two lines, so one of them stands out whatever the photo is like.
                                    if (active)
                                        Box(
                                            Modifier.fillMaxSize()
                                                .border(3.dp, MaterialTheme.colorScheme.primary, mediaTileShape())
                                                .padding(3.dp)
                                                .border(1.dp, MaterialTheme.colorScheme.onPrimary, mediaTileShape())
                                        )
                                }
                            }
                        }
                    }
                    item {
                        if (preview != null)
                            Button(
                                enabled = !busy,
                                onClick = {
                                    val snapshot = preview!!
                                    val key = selected.key()
                                    mutate {
                                        val savedId = repository.save(snapshot, key)
                                        if (onOpenStack != null) {
                                            home()
                                            tab = 0
                                            onOpenStack(savedId)
                                        } else {
                                            stackId = savedId
                                            preview = null
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("stack-save"),
                            ) {
                                Text(stringResource(R.string.stacks_save))
                            }
                        else if (stack != null)
                            Button(
                                enabled =
                                    !busy &&
                                        (selected.media.volumeName != stack?.coverVolumeName ||
                                            selected.media.mediaStoreId !=
                                                stack?.coverMediaStoreId),
                                onClick = {
                                    val current = stack!!
                                    mutate {
                                        repository.setCover(
                                            current.stackId,
                                            current.revision,
                                            selected.key(),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("stack-set-cover"),
                            ) {
                                Text(stringResource(R.string.stacks_choose_cover))
                            }
                    }
                }
            }
            error?.let { id ->
                item {
                    Text(
                        stringResource(id),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            item { GalleryProgressSlot(busy) }
        }
        }
    }
}

@Composable
private fun StackComparison(
    photo: PhotoStackPhoto,
    loader: ThumbnailLoader?,
    zoom: Float,
    label: Int,
    modifier: Modifier,
) {
    Column(
        modifier.testTag(
            if (label == R.string.stacks_cover) "stack-comparison-cover"
            else "stack-comparison-selected"
        )
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        StackImage(
            photo.key(),
            photo.media.generationModified,
            loader,
            Modifier.fillMaxWidth().height(230.dp),
            1024,
            zoom,
        )
        Text(
            photo.media.displayName ?: stringResource(R.string.stacks_photo),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Always decode/cache by original source identity and generation, never a previous rendered frame.
 */
@Composable
private fun StackImage(
    key: MediaKey?,
    generation: Long,
    loader: ThumbnailLoader?,
    modifier: Modifier,
    size: Int,
    zoom: Float = 1f,
    contentScale: ContentScale = ContentScale.Fit,
    /** Whether something is behind the picture. */
    plate: Boolean = true,
    onPicture: (Bitmap?) -> Unit = {},
) {
    val request =
        remember(key, generation, size) {
            key?.let { ThumbnailRequest(it, generation, size, size) }
        }
    val picture by
        produceState(MediaTilePicture(null), request, loader) {
            value = MediaTilePicture(null)
            try {
                value = MediaTilePicture(request?.let { loader?.load(it) })
                onPicture(value.bitmap)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                value = MediaTilePicture(null, failed = true)
            }
        }
    Surface(
        modifier,
        color = if (plate) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
            val image = picture.bitmap
            if (image == null)
                if (picture.failed) BrokenMediaPlate(isVideo = false)
                else Icon(
                    GalleryIcons.Image,
                    stringResource(R.string.stacks_photo),
                    Modifier.size(24.dp),
                )
            else
                Image(
                    image.asImageBitmap(),
                    null,
                    Modifier.fillMaxSize()
                        .testTag("stack-image-loaded-${key?.stackKey()}-$size")
                        .graphicsLayer(scaleX = zoom, scaleY = zoom),
                    contentScale = contentScale,
                )
        }
    }
}
