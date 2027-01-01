package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.graphics.vector.ImageVector
import android.graphics.Bitmap
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.*
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorRow
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.GallerySelectionAction
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.MediaTileContextMenu
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsMenuItem
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileDate
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.rememberMediaTileMenuState
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.designsystem.videoDurationDescription
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.thumbnail.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage

private enum class SmartPage {
    Home,
    Editor,
    Preview,
    Topics,
    People,
    Detail,
    Exclusions,
    Pending,
}

private fun MediaItemEntity.smartKey() = MediaKey(volumeName, mediaStoreId)

private fun MediaKey.tag() = "$volumeName:$mediaStoreId"

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SmartAlbumsContent(
    repository: GallerySmartAlbumRepository,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
    onAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by rememberSaveable { mutableStateOf(SmartPage.Home) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by
        rememberSaveable(stateSaver = SmartAlbumDraft.Saver) { mutableStateOf(SmartAlbumDraft()) }
    var original by
        rememberSaveable(stateSaver = SmartAlbumDraft.Saver) { mutableStateOf(SmartAlbumDraft()) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var undo by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var album by remember { mutableStateOf<SmartAlbumEntity?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(repository, selectedId, retry) {
        album = null
        loaded = false
        try {
            selectedId?.let {
                repository.observe(it).collect { row ->
                    album = row
                    loaded = true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = R.string.smart_error
        }
    }
    fun home() {
        page = SmartPage.Home
        selectedId = null
        error = null
        undo = null
    }
    fun leaveEditor() {
        page = if (draft.albumId == null) SmartPage.Home else SmartPage.Detail
        error = null
    }
    fun back() {
        if (busy) return
        error = null
        when (page) {
            SmartPage.Home -> onBack()
            SmartPage.Editor -> if (draft != original) discard = true else leaveEditor()
            SmartPage.Preview,
            SmartPage.Topics,
            SmartPage.People -> page = SmartPage.Editor
            SmartPage.Pending -> page = SmartPage.Preview
            SmartPage.Exclusions -> page = SmartPage.Detail
            SmartPage.Detail -> home()
        }
    }
    fun edit(row: SmartAlbumEntity?) {
        draft = row?.let(SmartAlbumDraft::from) ?: SmartAlbumDraft()
        original = draft
        page = SmartPage.Editor
        error = null
    }
    fun mutate(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SmartAlbumChanged) {
                error = R.string.smart_changed
            } catch (_: Exception) {
                error = R.string.smart_error
            } finally {
                busy = false
            }
        }
    }
    BackHandler { back() }
    if (discard)
        SmartConfirm(
            R.string.smart_discard,
            R.string.smart_discard_hint,
            onCancel = { discard = false },
        ) {
            discard = false
            draft = original
            leaveEditor()
        }
    if (deleting)
        SmartConfirm(
            R.string.smart_delete,
            R.string.smart_delete_hint,
            onCancel = { deleting = false },
        ) {
            deleting = false
            val row = album ?: return@SmartConfirm
            mutate {
                repository.delete(row.albumId, row.revision)
                home()
            }
        }
    val title =
        when (page) {
            SmartPage.Home -> stringResource(R.string.smart_title)
            SmartPage.Editor ->
                stringResource(
                    if (draft.albumId == null) R.string.smart_create else R.string.smart_edit
                )
            SmartPage.Preview -> stringResource(R.string.smart_preview)
            SmartPage.Topics -> stringResource(R.string.smart_topic)
            SmartPage.People -> stringResource(R.string.smart_person)
            SmartPage.Exclusions,
            SmartPage.Pending -> stringResource(R.string.smart_excluded)
            SmartPage.Detail -> album?.name ?: stringResource(R.string.smart_title)
        }
    val stale = draft.albumId != null && loaded && album?.revision != draft.revision
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier =
            modifier.testTag("smart-albums-screen").semantics { testTagsAsResourceId = true },
        topBar = {
            Column(Modifier.fillMaxWidth()) {
                // back() ignores presses while a change is being saved.
                GalleryTopAppBar(
                    title = title,
                    onBack = { back() },
                    navigationContentDescription = stringResource(R.string.smart_back),
                    modifier = Modifier.testTag("smart-top-bar").semantics { heading() },
                    // The shell scaffold already placed this route below the status bar.
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    actions = {
                        var menuOpen by remember { mutableStateOf(false) }
                        val row = album
                        when {
                            page == SmartPage.Home -> {
                                IconButton(
                                    onClick = {
                                        selectedId = null
                                        edit(null)
                                    },
                                    modifier = Modifier.testTag("smart-create"),
                                ) {
                                    Icon(
                                        GalleryIcons.Plus,
                                        contentDescription = stringResource(R.string.smart_create),
                                    )
                                }
                                SmartMenu(menuOpen, { menuOpen = it }) {
                                    GalleryMenuItem(
                                        text = stringResource(R.string.smart_analysis),
                                        onClick = {
                                            menuOpen = false
                                            onAnalysis()
                                        },
                                        icon = GalleryIcons.Settings,
                                        testTag = "smart-analysis",
                                    )
                                }
                            }
                            page == SmartPage.Editor ->
                                IconButton(
                                    onClick = { page = SmartPage.Preview },
                                    enabled = !busy && draft.validYear && !stale,
                                    modifier = Modifier.testTag("smart-preview"),
                                ) {
                                    Icon(
                                        GalleryIcons.Search,
                                        contentDescription = stringResource(R.string.smart_preview),
                                    )
                                }
                            page == SmartPage.Detail && row != null -> {
                                IconButton(
                                    onClick = { edit(row) },
                                    enabled = !busy,
                                    modifier = Modifier.testTag("smart-edit"),
                                ) {
                                    Icon(
                                        GalleryIcons.Edit,
                                        contentDescription = stringResource(R.string.smart_edit),
                                    )
                                }
                                SmartMenu(menuOpen, { menuOpen = it }) {
                                    GalleryMenuItem(
                                        text = stringResource(R.string.smart_excluded),
                                        onClick = {
                                            menuOpen = false
                                            page = SmartPage.Exclusions
                                        },
                                        icon = GalleryIcons.Block,
                                        enabled = !busy,
                                        testTag = "smart-manage-exclusions",
                                    )
                                    MediaTileDetailsMenuItem(onDone = { menuOpen = false })
                                    GalleryMenuDivider()
                                    GalleryMenuItem(
                                        text = stringResource(R.string.smart_delete),
                                        onClick = {
                                            menuOpen = false
                                            deleting = true
                                        },
                                        icon = GalleryIcons.Trash,
                                        enabled = !busy,
                                        destructive = true,
                                        testTag = "smart-delete",
                                    )
                                }
                            }
                        }
                    },
                )
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                GalleryProgressSlot(busy)
                error?.let { id ->
                    Text(
                        stringResource(id),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(
                        onClick = {
                            error = null
                            retry++
                        }
                    ) {
                        Text(stringResource(R.string.smart_retry))
                    }
                }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val content =
                Modifier.widthIn(max = if (page == SmartPage.Editor) 720.dp else 1000.dp)
                    .fillMaxSize()
            key(page) {
                when (page) {
                    SmartPage.Home ->
                        SmartHome(
                            repository,
                            content,
                            onOpen = {
                                selectedId = it
                                page = SmartPage.Detail
                            },
                            busy = busy,
                            onTemplate = { template, name ->
                                mutate {
                                    selectedId =
                                        repository.create(name, template.rule, emptyList())
                                    page = SmartPage.Detail
                                }
                            },
                        )
                    SmartPage.Editor ->
                        SmartEditor(
                            draft,
                            stale,
                            busy,
                            repository,
                            retry,
                            content,
                            onError = { error = it },
                            onDraft = { change -> draft = change(draft) },
                            onTopic = { page = SmartPage.Topics },
                            onPerson = { page = SmartPage.People },
                            onReload = { album?.let { edit(it) } },
                            onSave = {
                                val snapshot = draft
                                val rule = snapshot.rule() ?: return@SmartEditor
                                mutate {
                                    if (snapshot.albumId == null)
                                        selectedId =
                                            repository.create(
                                                snapshot.name,
                                                rule,
                                                snapshot.excluded,
                                            )
                                    else
                                        repository.update(
                                            snapshot.albumId,
                                            requireNotNull(snapshot.revision),
                                            snapshot.name,
                                            rule,
                                            snapshot.excluded,
                                        )
                                    page = SmartPage.Detail
                                    undo = null
                                }
                            },
                        )
                    SmartPage.Topics ->
                        SmartTopics(repository, draft.topic, content) {
                            draft = draft.copy(topic = it)
                            page = SmartPage.Editor
                        }
                    SmartPage.People ->
                        SmartPeople(repository, thumbnailLoader, draft.personId, content) { person
                            ->
                            draft =
                                draft.copy(
                                    personId = person?.clusterId,
                                    personVersion = person?.algorithmVersion,
                                )
                            page = SmartPage.Editor
                        }
                    SmartPage.Preview -> {
                        val rule = draft.rule()
                        if (rule != null && !stale)
                            SmartResults(
                                repository,
                                thumbnailLoader,
                                rule,
                                draft.excluded,
                                editing = if (draft.albumId != null) album else null,
                                id = null,
                                busy = busy,
                                retry = retry,
                                modifier = content,
                                onError = { error = it },
                                header = { inset ->
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Column(inset) {
                                            Text(stringResource(R.string.smart_preview_hint))
                                            if (draft.albumId != null)
                                                Text(
                                                    stringResource(
                                                        R.string.smart_existing_exclusions
                                                    )
                                                )
                                            OutlinedButton(
                                                onClick = { page = SmartPage.Pending },
                                                modifier =
                                                    Modifier.fillMaxWidth().testTag("smart-pending"),
                                            ) {
                                                Text(
                                                    stringResource(
                                                        R.string.smart_pending_count,
                                                        draft.excluded.size,
                                                    )
                                                )
                                            }
                                        }
                                    }
                                },
                                onExclude = { key ->
                                    if (draft.excluded.size >= 200) error = R.string.smart_limit
                                    else draft = draft.exclude(key)
                                },
                            )
                        else Text(stringResource(R.string.smart_changed), Modifier.padding(16.dp))
                    }
                    SmartPage.Pending ->
                        SmartPending(repository, thumbnailLoader, draft.excluded, content) {
                            draft = draft.include(it)
                        }
                    SmartPage.Detail,
                    SmartPage.Exclusions -> {
                        val row = album
                        if (row == null)
                            Column(content.padding(16.dp)) {
                                if (!loaded && error == null) GalleryIndeterminateProgressIndicator()
                                else {
                                    Text(stringResource(R.string.smart_missing))
                                    TextButton(onClick = { retry++ }) {
                                        Text(stringResource(R.string.smart_retry))
                                    }
                                    TextButton(onClick = { home() }) {
                                        Text(stringResource(R.string.smart_title))
                                    }
                                }
                            }
                        else if (page == SmartPage.Exclusions)
                            SmartExclusions(repository, thumbnailLoader, row, busy, content) { key
                                ->
                                mutate { repository.includeAgain(row.albumId, row.revision, key) }
                            }
                        else
                            SmartResults(
                                repository,
                                thumbnailLoader,
                                row.rule(),
                                emptyList(),
                                editing = null,
                                id = row.albumId,
                                busy = busy,
                                retry = retry,
                                modifier = content,
                                onError = { error = it },
                                header = { inset ->
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Column(inset, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SmartSummary(row, repository, retry) { error = it }
                                            undo?.let { receipt ->
                                                Surface(
                                                    color =
                                                        MaterialTheme.colorScheme
                                                            .secondaryContainer,
                                                    contentColor =
                                                        MaterialTheme.colorScheme
                                                            .onSecondaryContainer,
                                                    shape = MaterialTheme.shapes.medium,
                                                ) {
                                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                                        Text(
                                                            stringResource(
                                                                R.string.smart_excluded_notice
                                                            ),
                                                            modifier =
                                                                Modifier.semantics {
                                                                    liveRegion =
                                                                        LiveRegionMode.Polite
                                                                },
                                                        )
                                                        TextButton(
                                                            onClick = {
                                                                mutate {
                                                                    val applied =
                                                                        repository.undoExclude(
                                                                            SmartAlbumExclusionReceipt(
                                                                                receipt[0],
                                                                                MediaKey(
                                                                                    receipt[1],
                                                                                    receipt[2]
                                                                                        .toLong(),
                                                                                ),
                                                                                receipt[3],
                                                                            )
                                                                        )
                                                                    undo = null
                                                                    if (!applied)
                                                                        error =
                                                                            R.string.smart_changed
                                                                }
                                                            },
                                                            enabled = !busy,
                                                            modifier =
                                                                Modifier.testTag("smart-undo"),
                                                            colors =
                                                                ButtonDefaults.textButtonColors(
                                                                    contentColor =
                                                                        LocalContentColor.current
                                                                ),
                                                        ) {
                                                            Text(
                                                                stringResource(R.string.smart_undo)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                onExclude = { key ->
                                    mutate {
                                        val receipt =
                                            repository.exclude(row.albumId, row.revision, key)
                                        undo =
                                            arrayListOf(
                                                receipt.albumId,
                                                receipt.key.volumeName,
                                                receipt.key.mediaStoreId.toString(),
                                                receipt.token,
                                            )
                                    }
                                },
                            )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartHome(
    repository: GallerySmartAlbumRepository,
    modifier: Modifier,
    onOpen: (String) -> Unit,
    busy: Boolean,
    onTemplate: (SmartAlbumTemplate, String) -> Unit,
) {
    val albums = remember(repository) { repository.albums() }.collectAsLazyPagingItems()
    if (albums.itemCount == 0 && albums.loadState.refresh is LoadState.NotLoading) {
        SmartEmptyHome(repository, modifier, busy, onTemplate)
        return
    }
    LazyColumn(
        modifier.testTag("smart-list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.smart_local))
        }
        item { SmartPagingStatus(albums, R.string.smart_empty_albums) }
        items(albums.itemCount, key = albums.itemKey { it.albumId }) { index ->
            albums[index]?.let { row ->
                OutlinedCard(
                    onClick = { onOpen(row.albumId) },
                    modifier = Modifier.fillMaxWidth().testTag("smart-album-${row.albumId}"),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(row.name, style = MaterialTheme.typography.titleLarge)
                        SmartSummary(row, repository, 0) {}
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartEmptyHome(
    repository: GallerySmartAlbumRepository,
    modifier: Modifier,
    busy: Boolean,
    onTemplate: (SmartAlbumTemplate, String) -> Unit,
) {
    val topPerson by
        produceState<SmartAlbumPersonOption?>(null, repository) {
            value =
                try {
                    repository.topPerson()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
        }
    val templates = remember(topPerson) { smartAlbumTemplates(topPerson) }
    Column(
        modifier.verticalScroll(rememberScrollState()).testTag("smart-empty"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            GalleryEmptyState(
                title = stringResource(R.string.smart_title),
                body = stringResource(R.string.smart_empty_body),
                icon = GalleryIcons.Collections,
                hero = true,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                templates.forEach { template ->
                    val name =
                        template.nameArg?.let { stringResource(template.nameRes, it) }
                            ?: stringResource(template.nameRes)
                    OutlinedCard(
                        onClick = { onTemplate(template, name) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("smart-template-${template.id}"),
                    ) {
                        ListItem(
                            leadingContent = {
                                Icon(
                                    when (template.icon) {
                                        SmartTemplateIcon.Screenshots -> GalleryIcons.Photo
                                        SmartTemplateIcon.Videos -> GalleryIcons.Video
                                        SmartTemplateIcon.Raw -> GalleryIcons.Photo
                                        SmartTemplateIcon.Person -> GalleryIcons.Search
                                        SmartTemplateIcon.Favorites -> GalleryIcons.Heart
                                    },
                                    contentDescription = null,
                                )
                            },
                            headlineContent = { Text(name) },
                            supportingContent = {
                                Text(stringResource(template.summaryRes), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartEditor(
    draft: SmartAlbumDraft,
    stale: Boolean,
    busy: Boolean,
    repository: GallerySmartAlbumRepository,
    retry: Int,
    modifier: Modifier,
    onError: (Int) -> Unit,
    onDraft: ((SmartAlbumDraft) -> SmartAlbumDraft) -> Unit,
    onTopic: () -> Unit,
    onPerson: () -> Unit,
    onReload: () -> Unit,
    onSave: () -> Unit,
) {
    val person = smartPerson(repository, draft.personId, draft.personVersion, retry, onError)
    LazyColumn(
        modifier.widthIn(max = 720.dp).testTag("smart-list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { Text(stringResource(R.string.smart_rule_hint)) }
        if (stale)
            item {
                Text(stringResource(R.string.smart_changed))
                OutlinedButton(
                    onClick = onReload,
                    modifier = Modifier.fillMaxWidth().testTag("smart-reload"),
                ) {
                    Text(stringResource(R.string.smart_reload))
                }
            }
        item {
            OutlinedTextField(
                draft.name,
                { value -> onDraft { current -> current.copy(name = value.take(80)) } },
                enabled = !busy,
                label = { Text(stringResource(R.string.smart_name)) },
                isError = draft.name.isNotEmpty() && !draft.validName,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("smart-name"),
            )
        }
        item {
            Text(stringResource(R.string.smart_media_kind), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (kind in SmartMediaKind.entries)
                    FilterChip(
                        selected = draft.kind == kind,
                        onClick = {
                            onDraft { current ->
                                // Video has no topic or person analysis.
                                if (kind == SmartMediaKind.Video)
                                    current.copy(
                                        mediaKind = kind.name,
                                        topic = null,
                                        personId = null,
                                        personVersion = null,
                                    )
                                else current.copy(mediaKind = kind.name, minDurationMinutes = "")
                            }
                        },
                        enabled = !busy,
                        label = { Text(smartKindLabel(kind)) },
                        modifier = Modifier.testTag("smart-kind-${kind.name.lowercase()}"),
                    )
            }
        }
        if (draft.kind == SmartMediaKind.Video)
            item {
                OutlinedTextField(
                    draft.minDurationMinutes,
                    { value ->
                        onDraft { current ->
                            current.copy(minDurationMinutes = value.filter { it in '0'..'9' }.take(4))
                        }
                    },
                    enabled = !busy,
                    label = { Text(stringResource(R.string.smart_min_duration)) },
                    supportingText = {
                        Text(
                            stringResource(
                                if (draft.validMinutes) R.string.smart_min_duration_hint
                                else R.string.smart_min_duration_error
                            )
                        )
                    },
                    isError = !draft.validMinutes,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("smart-min-duration"),
                )
            }
        item {
            SmartPickerRow(
                headline = stringResource(R.string.smart_topic),
                value = smartTopic(draft.topic),
                enabled = !busy && draft.kind != SmartMediaKind.Video,
                tag = "smart-topic",
                onClick = onTopic,
            )
        }
        item {
            SmartPickerRow(
                headline = stringResource(R.string.smart_person),
                value =
                    if (draft.personId == null) stringResource(R.string.smart_any_person)
                    else
                        person?.displayName
                            ?: stringResource(
                                if (person == null) R.string.smart_unavailable_person
                                else R.string.smart_unnamed_person
                            ),
                enabled = !busy && draft.kind != SmartMediaKind.Video,
                tag = "smart-person",
                onClick = onPerson,
            )
        }
        item {
            OutlinedTextField(
                draft.year,
                { value -> onDraft { current -> current.copy(year = value.take(4)) } },
                enabled = !busy && !draft.thisMonth,
                label = { Text(stringResource(R.string.smart_year)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (draft.validYear) R.string.smart_year_hint
                            else R.string.smart_year_error
                        )
                    )
                },
                isError = !draft.validYear,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("smart-year"),
            )
        }
        item {
            val monthLabel = stringResource(R.string.smart_this_month)
            Row(
                Modifier.fillMaxWidth().testTag("smart-this-month-row"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(monthLabel, Modifier.weight(1f))
                Switch(
                    draft.thisMonth,
                    { value ->
                        onDraft { current ->
                            current.copy(thisMonth = value, year = if (value) "" else current.year)
                        }
                    },
                    enabled = !busy,
                    modifier =
                        Modifier.testTag("smart-this-month").semantics {
                            contentDescription = monthLabel
                        },
                )
            }
        }
        item {
            val favoriteLabel = stringResource(R.string.smart_favorites)
            Row(
                Modifier.fillMaxWidth().testTag("smart-favorites-row"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.smart_favorites), Modifier.weight(1f))
                Switch(
                    draft.favorites,
                    { value -> onDraft { current -> current.copy(favorites = value) } },
                    enabled = !busy,
                    modifier =
                        Modifier.testTag("smart-favorites").semantics {
                            contentDescription = favoriteLabel
                        },
                )
            }
        }
        item {
            Button(
                onClick = onSave,
                enabled = !busy && draft.validName && draft.validYear && draft.validMinutes && !stale,
                modifier = Modifier.fillMaxWidth().testTag("smart-save"),
            ) {
                Text(stringResource(R.string.smart_save))
            }
            Text(stringResource(R.string.smart_live), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SmartTopics(
    repository: GallerySmartAlbumRepository,
    selected: String?,
    modifier: Modifier,
    onSelect: (String?) -> Unit,
) {
    val topics = remember(repository) { repository.topics() }.collectAsLazyPagingItems()
    LazyColumn(modifier.testTag("smart-list"), contentPadding = PaddingValues(16.dp)) {
        item {
            Text(stringResource(R.string.smart_analysis_hint))
            SmartOption(
                stringResource(R.string.smart_any_topic),
                selected == null,
                "smart-topic-any",
            ) {
                onSelect(null)
            }
        }
        item { SmartPagingStatus(topics, R.string.smart_empty_topics, GalleryIcons.Collections) }
        items(topics.itemCount, key = topics.itemKey { it }) { index ->
            topics[index]?.let { topic ->
                SmartOption(smartTopic(topic), selected == topic, "smart-topic-$topic") {
                    onSelect(topic)
                }
            }
        }
    }
}

@Composable
private fun SmartPeople(
    repository: GallerySmartAlbumRepository,
    loader: ThumbnailLoader?,
    selected: String?,
    modifier: Modifier,
    onSelect: (SmartAlbumPersonOption?) -> Unit,
) {
    val people = remember(repository) { repository.people() }.collectAsLazyPagingItems()
    LazyColumn(modifier.testTag("smart-list"), contentPadding = PaddingValues(16.dp)) {
        item {
            Text(stringResource(R.string.smart_analysis_hint))
            SmartOption(
                stringResource(R.string.smart_any_person),
                selected == null,
                "smart-person-any",
            ) {
                onSelect(null)
            }
        }
        item { SmartPagingStatus(people, R.string.smart_empty_people, GalleryIcons.User) }
        items(
            people.itemCount,
            key = people.itemKey { it.clusterId + ":" + it.algorithmVersion },
        ) { index ->
            people[index]?.let { person ->
                val cover =
                    smartValue(
                        remember(repository, person) {
                            repository.personCover(person.clusterId, person.algorithmVersion)
                        },
                        0,
                    ) {}
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { onSelect(person) }
                        .padding(vertical = 8.dp)
                        .testTag("smart-person-${person.clusterId}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmartImage(cover, loader, Modifier.size(72.dp))
                    Text(
                        person.displayName ?: stringResource(R.string.smart_unnamed_person),
                        Modifier.weight(1f).padding(12.dp),
                    )
                    RadioButton(selected == person.clusterId, onClick = null)
                }
            }
        }
    }
}

@Composable
private fun SmartOption(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
            .heightIn(min = 48.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(8.dp))
    }
}

@Composable
private fun smartTopic(topic: String?): String =
    when (topic) {
        null -> stringResource(R.string.smart_any_topic)
        "beach" -> stringResource(R.string.smart_beach)
        "nature" -> stringResource(R.string.smart_nature)
        "city" -> stringResource(R.string.smart_city)
        "coffee" -> stringResource(R.string.smart_coffee)
        else -> topic
    }

@Composable
private fun smartPerson(
    repository: GallerySmartAlbumRepository,
    id: String?,
    version: String?,
    retry: Int,
    onError: (Int) -> Unit,
): SmartAlbumPersonOption? =
    if (id == null || version == null) null
    else
        smartValue(
            remember(repository, id, version) { repository.person(id, version) },
            retry,
            onError,
        )

@Composable
private fun <T> smartValue(flow: Flow<T>, retry: Int, onError: (Int) -> Unit): T? {
    val error by rememberUpdatedState(onError)
    return produceState<T?>(null, flow, retry) {
            value = null
            try {
                flow.collect { value = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error(R.string.smart_error)
            }
        }
        .value
}

@Composable
private fun SmartSummary(
    row: SmartAlbumEntity,
    repository: GallerySmartAlbumRepository,
    retry: Int,
    onError: (Int) -> Unit,
) {
    val rule = row.rule()
    val person = smartPerson(repository, row.personClusterId, row.personAlgorithmVersion, retry, onError)
    SmartRuleLine(
        kind = smartKindLabel(rule.mediaKind),
        minMinutes = rule.minDurationMillis?.let { (it / 60_000L).toInt() },
        topic = row.topic?.let { smartTopic(it) },
        person = if (row.personClusterId == null) null
            else person?.let { it.displayName ?: stringResource(R.string.smart_unnamed_person) }
                ?: stringResource(R.string.smart_unavailable_person),
        year = row.year,
        thisMonth = row.thisMonth,
        favoritesOnly = row.favoritesOnly,
    )
}

@Composable
private fun smartKindLabel(kind: SmartMediaKind) =
    stringResource(
        when (kind) {
            SmartMediaKind.Photos -> R.string.smart_kind_photos
            SmartMediaKind.Video -> R.string.smart_kind_video
            SmartMediaKind.Raw -> R.string.smart_kind_raw
            SmartMediaKind.Screenshot -> R.string.smart_kind_screenshot
            SmartMediaKind.Selfie -> R.string.smart_kind_selfie
        }
    )

@Composable
private fun SmartResults(
    repository: GallerySmartAlbumRepository,
    loader: ThumbnailLoader?,
    rule: SmartAlbumRule,
    excluded: List<MediaKey>,
    editing: SmartAlbumEntity?,
    id: String?,
    busy: Boolean,
    retry: Int,
    modifier: Modifier,
    onError: (Int) -> Unit,
    /** Gets the padding its items need to line up with the page. */
    header: LazyGridScope.(Modifier) -> Unit,
    onExclude: (MediaKey) -> Unit,
) {
    val flow =
        remember(repository, rule, excluded, editing, id) {
            if (id == null) repository.preview(rule, excluded, editing) else repository.media(id)
        }
    val photos = flow.collectAsLazyPagingItems()
    val count =
        smartValue(
            remember(repository, rule, excluded, editing, id) {
                if (id == null) repository.previewCount(rule, excluded, editing)
                else repository.count(id)
            },
            retry,
            onError,
        )
    val density = LocalDensity.current.density
    AdaptiveMediaGrid(
        modifier = modifier,
        gridModifier = Modifier.testTag("smart-grid"),
        topPadding = 16.dp,
        bottomPadding = 16.dp,
        details = LocalThumbnailTileSettings.current.showDetails,
    ) { layout ->
        val inset = Modifier.padding(horizontal = layout.headerInset).padding(bottom = 12.dp)
        header(inset)
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(inset) {
                if (count != null)
                    Text(
                        stringResource(R.string.smart_matches, count),
                        style = MaterialTheme.typography.titleMedium,
                        modifier =
                            Modifier.testTag("smart-count").semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                    )
                if (photos.itemCount > 0)
                    Text(
                        stringResource(R.string.smart_exclude_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                SmartPagingStatus(photos, R.string.smart_empty_results, GalleryIcons.Search)
            }
        }
        items(photos.itemCount, key = photos.itemKey { it.smartKey().tag() }) { index ->
            val photo = photos[index]
            if (photo == null) MediaGridTilePlaceholder()
            else SmartPhotoTile(photo, loader, layout.cellSizePx(density), enabled = !busy) { onExclude(photo.smartKey()) }
        }
    }
}

/** A photo of the album. It has one action, leaving it out, which a tap or a long press offers in a menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmartPhotoTile(
    photo: MediaItemEntity,
    loader: ThumbnailLoader?,
    sizePx: Int,
    enabled: Boolean,
    onExclude: () -> Unit,
) {
    val key = photo.smartKey()
    val (bitmap, failed) = rememberMediaTilePicture(loader, ThumbnailRequest(key, photo.generationModified, sizePx, sizePx))
    val isVideo = photo.mediaType == 3
    val name = photo.displayName ?: stringResource(R.string.smart_photo)
    val date = mediaTileDate(photo.timelineSortMillis)
    val description = mediaTileDescription(
        base = listOfNotNull(
            name,
            if (isVideo) videoDurationDescription(photo.durationMillis, photo.needsProbe) else null,
            date,
        ).joinToString(", "),
        isFavorite = photo.isFavorite,
        displayName = photo.displayName,
        isVideo = isVideo,
        failed = failed,
    )
    val excludePhoto = stringResource(R.string.smart_exclude_photo, name)
    val menu = rememberMediaTileMenuState()
    val openMenu = { menu.open(DpOffset.Zero) }
    val press = rememberMediaTilePress()
    MediaGridTile(
        press = press,
        mediaKey = key,
        kind = if (isVideo) MediaKind.Video else MediaKind.Image,
        title = name,
        displayName = photo.displayName,
        isFavorite = photo.isFavorite,
        durationMillis = photo.durationMillis,
        bitmap = bitmap,
        failed = failed,
        sizePx = sizePx,
        modifier = Modifier
            .testTag("smart-photo-${key.tag()}")
            .clearAndSetSemantics {
                contentDescription = description
                if (enabled) {
                    onClick { openMenu(); true }
                    customActions = listOf(CustomAccessibilityAction(excludePhoto) { onExclude(); true })
                } else {
                    disabled()
                }
            }
            .combinedClickable(press.source, press.indication, enabled = enabled, onClick = openMenu, onLongClick = openMenu),
        supportingText = date,
        detailsPending = photo.needsProbe,
        placeholderIcon = GalleryIcons.Image,
    ) {
        MediaTileContextMenu(
            expanded = menu.expanded,
            onDismiss = menu::dismiss,
            actions = listOf(
                GallerySelectionAction(
                    label = stringResource(R.string.smart_exclude),
                    icon = GalleryIcons.Block,
                    onClick = onExclude,
                    enabled = enabled,
                    testTag = "smart-exclude-${key.tag()}",
                ),
            ),
        )
    }
}

@Composable
private fun SmartPending(
    repository: GallerySmartAlbumRepository,
    loader: ThumbnailLoader?,
    keys: List<MediaKey>,
    modifier: Modifier,
    onInclude: (MediaKey) -> Unit,
) {
    if (keys.isEmpty()) GalleryNoticePage(
        modifier.testTag("smart-list"),
        PaddingValues(16.dp),
        header = { Text(stringResource(R.string.smart_pending_hint)) },
    ) {
        GalleryInlineEmpty(stringResource(R.string.smart_empty_exclusions), Modifier.width(IntrinsicSize.Max), GalleryIcons.Block)
    } else LazyColumn(
        modifier.testTag("smart-list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.smart_pending_hint)) }
        items(keys, key = { it.tag() }) { key ->
            SmartExcludedRow(repository, loader, key, false, onInclude)
        }
    }
}

@Composable
private fun SmartExclusions(
    repository: GallerySmartAlbumRepository,
    loader: ThumbnailLoader?,
    row: SmartAlbumEntity,
    busy: Boolean,
    modifier: Modifier,
    onInclude: (MediaKey) -> Unit,
) {
    val exclusions =
        remember(repository, row.albumId) { repository.exclusions(row.albumId) }
            .collectAsLazyPagingItems()
    if (exclusions.itemCount == 0) GalleryNoticePage(
        modifier.testTag("smart-list"),
        PaddingValues(16.dp),
        header = { Text(stringResource(R.string.smart_restore_hint)) },
    ) {
        SmartPagingStatus(exclusions, R.string.smart_empty_exclusions, GalleryIcons.Block, Modifier.width(IntrinsicSize.Max))
    } else LazyColumn(
        modifier.testTag("smart-list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.smart_restore_hint))
            SmartPagingStatus(exclusions, R.string.smart_empty_exclusions, GalleryIcons.Block)
        }
        items(
            exclusions.itemCount,
            key = exclusions.itemKey { it.volumeName + ":" + it.mediaStoreId },
        ) { index ->
            exclusions[index]?.let { x ->
                SmartExcludedRow(
                    repository,
                    loader,
                    MediaKey(x.volumeName, x.mediaStoreId),
                    busy,
                    onInclude,
                )
            }
        }
    }
}

@Composable
private fun SmartExcludedRow(
    repository: GallerySmartAlbumRepository,
    loader: ThumbnailLoader?,
    key: MediaKey,
    busy: Boolean,
    onInclude: (MediaKey) -> Unit,
) {
    val photo = smartValue(remember(repository, key) { repository.source(key) }, 0) {}
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SmartImage(photo, loader, Modifier.size(64.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(photo?.displayName ?: stringResource(R.string.smart_unavailable_photo))
                TextButton(
                    onClick = { onInclude(key) },
                    enabled = !busy,
                    modifier = Modifier.testTag("smart-include-${key.tag()}"),
                ) {
                    Text(stringResource(R.string.smart_include))
                }
            }
        }
    }
}

@Composable
private fun <T : Any> SmartPagingStatus(
    items: LazyPagingItems<T>,
    empty: Int,
    icon: ImageVector = GalleryIcons.AutoAwesome,
    emptyModifier: Modifier = Modifier,
) {
    if (items.loadState.refresh is LoadState.Loading && items.itemCount == 0) GalleryIndeterminateProgressIndicator()
    else if (items.loadState.refresh is LoadState.NotLoading && items.itemCount == 0)
        GalleryInlineEmpty(stringResource(empty), emptyModifier, icon)
    if (items.loadState.refresh is LoadState.Error || items.loadState.append is LoadState.Error)
        GalleryLoadErrorRow({ items.retry() })
    if (items.loadState.append is LoadState.Loading)
        GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun SmartImage(photo: MediaItemEntity?, loader: ThumbnailLoader?, modifier: Modifier) {
    val request =
        remember(photo?.smartKey(), photo?.generationModified) {
            photo?.let { ThumbnailRequest(it.smartKey(), it.generationModified, 384, 384) }
        }
    key(request, loader) {
        val picture by
            produceState(MediaTilePicture(null), request, loader) {
                try {
                    value = MediaTilePicture(request?.let { loader?.load(it) })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    value = MediaTilePicture(null, failed = true)
                }
            }
        Surface(
            modifier,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                picture.bitmap?.let {
                    Image(
                        it.asImageBitmap(),
                        photo?.displayName,
                        Modifier.fillMaxSize()
                            .testTag("smart-image-loaded-${photo?.smartKey()?.tag()}"),
                        contentScale = ContentScale.Crop,
                    )
                }
                    ?: if (picture.failed) BrokenMediaPlate(isVideo = photo?.mimeType?.startsWith("video/") == true) else Icon(
                        GalleryIcons.Image,
                        stringResource(R.string.smart_photo),
                        Modifier.size(24.dp),
                    )
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SmartConfirm(title: Int, hint: Int, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        onDismissRequest = onCancel,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(hint)) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("smart-confirm")) {
                Text(stringResource(title))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.smart_cancel)) }
        },
    )
}

@Composable
private fun SmartMenu(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    items: @Composable ColumnScope.() -> Unit,
) {
    Box {
        IconButton(onClick = { onOpenChange(true) }, modifier = Modifier.testTag("smart-menu")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.smart_more))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { onOpenChange(false) }, content = items)
    }
}

@Composable
private fun SmartPickerRow(
    headline: String,
    value: String,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(headline) },
        supportingContent = { Text(value) },
        trailingContent = { Icon(GalleryIcons.ChevronForward, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag),
    )
}
