package com.librestatic.lightforge.feature.collections

import android.content.ClipData
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorRow
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorState
import com.librestatic.lightforge.core.designsystem.GallerySnackbarHost
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.DocumentCategory
import com.librestatic.lightforge.core.data.GalleryDocumentRepository
import com.librestatic.lightforge.core.database.DocumentRow
import com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.MediaGridTile
import com.librestatic.lightforge.core.designsystem.MediaGridTilePlaceholder
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsMenuItem
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import com.librestatic.lightforge.core.designsystem.headerInset
import com.librestatic.lightforge.core.designsystem.mediaTileDescription
import com.librestatic.lightforge.core.designsystem.mediaTileSemantics
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePicture
import com.librestatic.lightforge.core.designsystem.rememberMediaTilePress
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.isOnDevice
import com.librestatic.lightforge.core.model.isServer
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage

private fun DocumentRow.key() = MediaKey(media.volumeName, media.mediaStoreId)

private fun MediaKey.saved() = "$volumeName:$mediaStoreId"

private fun String.mediaKey() = MediaKey(substringBeforeLast(':'), substringAfterLast(':').toLong())

internal fun DocumentCategory.label() =
    when (this) {
        DocumentCategory.All -> R.string.documents_all
        DocumentCategory.Suggested -> R.string.documents_suggested
        DocumentCategory.Receipt -> R.string.documents_receipts
        DocumentCategory.Ticket -> R.string.documents_tickets
        DocumentCategory.Note -> R.string.documents_notes
        DocumentCategory.Other -> R.string.documents_other
        DocumentCategory.Excluded -> R.string.documents_excluded
    }

/** Where on-device document analysis stands, so an empty Documents screen can say why it is empty. */
enum class DocumentsAnalysisStatus { NotStarted, Running, Paused }

internal data class DocumentsEmptyStatusText(val body: Int, val actionLabel: Int?)

internal fun documentsEmptyStatusText(status: DocumentsAnalysisStatus): DocumentsEmptyStatusText =
    when (status) {
        DocumentsAnalysisStatus.NotStarted -> DocumentsEmptyStatusText(R.string.documents_none_not_started, R.string.documents_none_start)
        DocumentsAnalysisStatus.Running -> DocumentsEmptyStatusText(R.string.documents_none_running, null)
        DocumentsAnalysisStatus.Paused -> DocumentsEmptyStatusText(R.string.documents_none_paused, R.string.documents_none_resume)
    }

@OptIn(ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun DocumentsContent(
    repository: GalleryDocumentRepository,
    thumbnailLoader: ThumbnailLoader?,
    onPdf: (List<MediaKey>) -> Unit,
    onPdfStudio: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onCreateMemory: ((List<MediaKey>) -> Unit)? = null,
    analysis: DocumentsAnalysisStatus = DocumentsAnalysisStatus.NotStarted,
    onStartAnalysis: (() -> Unit)? = null,
    onResumeAnalysis: (() -> Unit)? = null,
) {
    var showAutoArchive by rememberSaveable { mutableStateOf(false) }
    if (showAutoArchive) {
        DocumentAutoArchiveContent(
            repository.autoArchive,
            thumbnailLoader,
            onBack = { showAutoArchive = false },
            modifier = modifier,
        )
        return
    }
    val context = LocalContext.current
    // Measured container width, so multi-window and foldable postures switch layouts.
    BoxWithConstraints(modifier) {
    val wide =
        com.librestatic.lightforge.core.designsystem.galleryWindowClass(maxWidth) !=
            com.librestatic.lightforge.core.designsystem.GalleryWindowClass.Compact
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var categoryName by rememberSaveable { mutableStateOf(DocumentCategory.All.name) }
    val category = DocumentCategory.valueOf(categoryName)
    var query by rememberSaveable { mutableStateOf("") }
    var focused by rememberSaveable { mutableStateOf<String?>(null) }
    var selection by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    val rows =
        remember(repository, category, query) { repository.pages(category, query) }
            .collectAsLazyPagingItems()
    val failure = stringResource(R.string.documents_error)
    val changed = stringResource(R.string.documents_changed)
    val undo = stringResource(R.string.documents_undo)
    val copied = stringResource(R.string.documents_copied)
    fun mutate(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                snackbar.showSnackbar(failure)
            } finally {
                busy = false
            }
        }
    }
    val detail by
        produceState<DocumentRow?>(null, repository, focused) {
            value = null
            focused?.mediaKey()?.let { repository.observe(it).collect { row -> value = row } }
        }
    BackHandler(focused != null) { focused = null }
    // Back ends the selection before it leaves the screen, as in Photos.
    BackHandler(focused == null && selection.isNotEmpty()) { selection = arrayListOf() }
    val controls: @Composable ColumnScope.() -> Unit = {
        Text(
            stringResource(R.string.documents_hint),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(120) },
            label = { Text(stringResource(R.string.documents_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!(category == DocumentCategory.All && rows.itemCount == 0)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DocumentCategory.entries.forEach { filter ->
                    FilterChip(
                        selected = category == filter,
                        onClick = { categoryName = filter.name },
                        label = { Text(stringResource(filter.label())) },
                    )
                }
            }
        }
        Text(
            stringResource(R.string.documents_selection_hint),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 6.dp),
        )
    }
    val noDocumentsAtAll = category == DocumentCategory.All && query.isEmpty() && rows.itemCount == 0 &&
        rows.loadState.refresh is LoadState.NotLoading
    val noDocumentsState: @Composable (Modifier) -> Unit = { m ->
        val text = documentsEmptyStatusText(analysis)
        val action = when (analysis) {
            DocumentsAnalysisStatus.NotStarted -> onStartAnalysis
            DocumentsAnalysisStatus.Paused -> onResumeAnalysis
            DocumentsAnalysisStatus.Running -> null
        }
        GalleryEmptyState(
            title = stringResource(R.string.documents_none_title),
            body = stringResource(text.body),
            icon = GalleryIcons.Description,
            hero = true,
            actionLabel = if (action != null) text.actionLabel?.let { stringResource(it) } else null,
            onAction = action,
            modifier = m.testTag("documents-empty"),
        )
    }
    var showMore by remember { mutableStateOf(false) }
    // Screen-level actions live in the top bar; they do not apply to a focused document.
    val topBarActions: @Composable RowScope.() -> Unit = {
        if (focused == null) {
            IconButton(
                onClick = onPdfStudio,
                modifier = Modifier.testTag("documents-pdf-studio"),
            ) {
                Icon(GalleryIcons.PictureAsPdf, contentDescription = stringResource(R.string.documents_studio))
            }
            Box {
                IconButton(
                    onClick = { showMore = true },
                    modifier = Modifier.testTag("documents-more"),
                ) {
                    Icon(GalleryIcons.More, contentDescription = stringResource(R.string.documents_more_actions))
                }
                GalleryDropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                    GalleryMenuItem(
                        text = stringResource(R.string.document_auto_title),
                        onClick = {
                            showMore = false
                            showAutoArchive = true
                        },
                        icon = GalleryIcons.Archive,
                        testTag = "documents-auto-archive",
                    )
                    MediaTileDetailsMenuItem(onDone = { showMore = false })
                }
            }
        }
    }
    var deviceOnly by remember { mutableStateOf<DeviceOnlyQuestion?>(null) }
    deviceOnly?.let { asked ->
        AlertDialog(
            onDismissRequest = { deviceOnly = null },
            title = { Text(asked.label) },
            text = {
                Text(
                    pluralStringResource(R.plurals.documents_mixed_action, asked.onDevice, asked.onDevice) + " " +
                        pluralStringResource(R.plurals.documents_mixed_servers, asked.onServers, asked.onServers),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deviceOnly = null
                        asked.action()
                    },
                    modifier = Modifier.testTag("documents-mixed-confirm"),
                ) { Text(asked.label) }
            },
            dismissButton = { TextButton(onClick = { deviceOnly = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    val selectionBarVisible = focused == null && selection.isNotEmpty()
    val selectionBar: @Composable BoxScope.() -> Unit = {
        if (selectionBarVisible) {
            // A PDF and a memory are made from files of the device. The ones of servers stay selected.
            val (here, onServers) = selection.partition { it.mediaKey().isOnDevice }
            fun onlyHere(label: String, action: () -> Unit) {
                if (onServers.isEmpty()) action() else deviceOnly = DeviceOnlyQuestion(label, here.size, onServers.size, action)
            }
            val pdfLabel = stringResource(R.string.documents_prepare_pdf, here.size)
            val momentLabel = stringResource(R.string.manual_moment_title)
            com.librestatic.lightforge.core.designsystem.GallerySelectionBar(
                count = selection.size.toLong(),
                onClear = { selection = arrayListOf() },
                clearLabel = stringResource(R.string.documents_clear_selection),
                actions =
                    listOfNotNull(
                        com.librestatic.lightforge.core.designsystem.GallerySelectionAction(
                            label = pdfLabel,
                            icon = GalleryIcons.PictureAsPdf,
                            onClick = {
                                onlyHere(pdfLabel) {
                                    mutate {
                                        onPdf(repository.pdfKeys(here.map { it.mediaKey() }))
                                        selection = ArrayList(onServers)
                                    }
                                }
                            },
                            enabled = !busy,
                            testTag = "documents-create-pdf",
                        ).takeIf { here.isNotEmpty() },
                        onCreateMemory?.takeIf { here.isNotEmpty() }?.let { create ->
                            com.librestatic.lightforge.core.designsystem.GallerySelectionAction(
                                label = momentLabel,
                                icon = GalleryIcons.AutoAwesome,
                                onClick = { onlyHere(momentLabel) { create(here.map { it.mediaKey() }) } },
                                enabled = !busy && here.size in 1..120,
                                testTag = "documents-create-memory",
                            )
                        },
                    ),
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    val listBottomPadding = if (selectionBarVisible) 160.dp else 16.dp
    Scaffold(
        snackbarHost = { GallerySnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxSize().testTag("documents-screen").semantics { testTagsAsResourceId = true },
    ) { padding ->
        if (wide && focused == null) {
            Column(Modifier.padding(padding).fillMaxSize()) {
                com.librestatic.lightforge.core.designsystem.GalleryTopAppBar(
                    title = stringResource(R.string.documents_title),
                    onBack = onBack,
                    navigationContentDescription = stringResource(R.string.documents_back),
                    actions = topBarActions,
                    windowInsets = WindowInsets(0, 0, 0, 0),
                )
                if (noDocumentsAtAll) {
                    noDocumentsState(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp))
                    return@Scaffold
                }
                Row(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Column(
                        Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { controls() }
                    val stateOnly = rows.itemCount == 0 &&
                        (rows.loadState.refresh is LoadState.Error || rows.loadState.refresh is LoadState.NotLoading)
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize()) {
                    Text(
                        stringResource(category.label()) + " · " + rows.itemCount,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 4.dp).semantics { heading() },
                    )
                    if (stateOnly && rows.loadState.refresh is LoadState.Error)
                        GalleryLoadErrorState({ rows.retry() }, Modifier.weight(1f).fillMaxWidth().testTag("documents-error"))
                    else if (stateOnly)
                        GalleryEmptyState(
                            title = stringResource(R.string.documents_empty_title),
                            body = stringResource(R.string.documents_empty_body),
                            icon = GalleryIcons.Description,
                            hero = true,
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("documents-empty"),
                        )
                    else DocumentsGrid(
                        rows = rows,
                        thumbnailLoader = thumbnailLoader,
                        selection = selection,
                        busy = busy,
                        bottomPadding = listBottomPadding,
                        onOpen = { focused = it },
                        onSelectionChange = { selection = it },
                        modifier = Modifier.weight(1f).fillMaxWidth().testTag("documents-list"),
                    )
                    }
                    selectionBar()
                    }
                }
            }
            return@Scaffold
        }
        Box(Modifier.padding(padding).fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        com.librestatic.lightforge.core.designsystem.GalleryTopAppBar(
            title = stringResource(R.string.documents_title),
            onBack = { if (focused == null) onBack() else focused = null },
            navigationContentDescription = stringResource(R.string.documents_back),
            actions = topBarActions,
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        val stateOnly = rows.itemCount == 0 &&
            (rows.loadState.refresh is LoadState.Error || rows.loadState.refresh is LoadState.NotLoading)
        // The photo grid sets its own margins; everything else on this page keeps the usual one.
        val gridShown = focused == null && !noDocumentsAtAll && !stateOnly
        Column(
            Modifier.weight(1f).fillMaxWidth().widthIn(max = 1200.dp).padding(horizontal = if (gridShown) 0.dp else 16.dp),
        ) {
            if (focused == null) {
                // The controls take their own height (capped so the state stays visible) and the state
                // fills everything below them, so it centers in the leftover space.
                if (noDocumentsAtAll) noDocumentsState(Modifier.weight(1f).fillMaxWidth())
                else if (stateOnly) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val controlsMax = maxHeight * 0.6f
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.heightIn(max = controlsMax).verticalScroll(rememberScrollState()).testTag("documents-list")) {
                            controls()
                        }
                        if (rows.loadState.refresh is LoadState.Error)
                            GalleryLoadErrorState({ rows.retry() }, Modifier.weight(1f).fillMaxWidth().testTag("documents-error"))
                        else
                            GalleryEmptyState(
                                title = stringResource(R.string.documents_empty_title),
                                body = stringResource(R.string.documents_empty_body),
                                icon = GalleryIcons.Description,
                                hero = true,
                                modifier = Modifier.weight(1f).fillMaxWidth().testTag("documents-empty"),
                            )
                    }
                } else DocumentsGrid(
                    rows = rows,
                    thumbnailLoader = thumbnailLoader,
                    selection = selection,
                    busy = busy,
                    bottomPadding = listBottomPadding,
                    onOpen = { focused = it },
                    onSelectionChange = { selection = it },
                    modifier = Modifier.weight(1f).testTag("documents-list"),
                    header = { Column { controls() } },
                )
            } else {
                val row = detail
                if (row == null)
                    GalleryNoticePage(Modifier.weight(1f), PaddingValues(16.dp)) {
                        Text(stringResource(R.string.documents_unavailable), textAlign = TextAlign.Center)
                    }
                else
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            row.media.displayName ?: stringResource(R.string.documents_untitled),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        DocumentImage(row, thumbnailLoader, Modifier.fillMaxWidth().height(220.dp))
                        Text(
                            stringResource(R.string.documents_category),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                    DocumentCategory.Receipt,
                                    DocumentCategory.Ticket,
                                    DocumentCategory.Note,
                                    DocumentCategory.Other,
                                )
                                .forEach { value ->
                                    FilterChip(
                                        selected = row.category == value.name,
                                        enabled = !busy,
                                        onClick = {
                                            mutate { repository.classify(listOf(row.key()), value) }
                                        },
                                        label = { Text(stringResource(value.label())) },
                                    )
                                }
                        }
                        // Nobody looks for text in photos of servers, and a PDF is made from files of the device.
                        if (row.key().isOnDevice) {
                            Text(
                                stringResource(R.string.documents_text),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                row.ocrText?.takeIf { it.isNotBlank() }
                                    ?: stringResource(R.string.documents_no_text),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val documentsTextLabel = stringResource(R.string.documents_text)
                            OutlinedButton(
                                enabled = !row.ocrText.isNullOrBlank(),
                                onClick = {
                                    val clip =
                                        ClipData.newPlainText(
                                            documentsTextLabel,
                                            row.ocrText,
                                        )
                                    clip.description.extras =
                                        android.os.PersistableBundle().apply {
                                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                                        }
                                    context
                                        .getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(clip)
                                    // Android 13+ shows its own clipboard confirmation.
                                    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                                        scope.launch { snackbar.showSnackbar(copied) }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.documents_copy))
                            }
                            Button(
                                enabled = !busy,
                                onClick = { mutate { onPdf(repository.pdfKeys(listOf(row.key()))) } },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.documents_prepare_pdf, 1))
                            }
                        }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                mutate {
                                    val token = repository.archive(row.key(), !row.archived)
                                    // The snackbar waits for its dismissal; keep it out of the busy
                                    // window so the screen controls stay usable meanwhile.
                                    scope.launch {
                                        try {
                                            snackbar.currentSnackbarData?.dismiss()
                                            if (
                                                snackbar.showSnackbar(
                                                    changed,
                                                    actionLabel = undo,
                                                    duration = SnackbarDuration.Long,
                                                ) == SnackbarResult.ActionPerformed &&
                                                    !repository.undo(token)
                                            )
                                                snackbar.showSnackbar(failure)
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            snackbar.showSnackbar(failure)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(
                                    if (row.archived) R.string.documents_unarchive
                                    else R.string.documents_archive
                                )
                            )
                        }
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                mutate {
                                    repository.classify(
                                        listOf(row.key()),
                                        DocumentCategory.Excluded,
                                    )
                                    focused = null
                                    selection = ArrayList(selection - row.key().saved())
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.documents_exclude))
                        }
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                mutate {
                                    repository.clearClassification(row.key())
                                    focused = null
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.documents_reset))
                        }
                        Spacer(Modifier.height(16.dp))
                    }
            }
        }
        }
        selectionBar()
        }
    }
    }
}

/**
 * The documents as the shared photo grid: plain squares, or cards with the name and the category in the
 * detailed view. A tap opens a document; a long press starts a selection, and then a tap adds or removes.
 * [header] (the filter controls on compact windows) scrolls away as the grid's first full-width item.
 */
@Composable
internal fun DocumentsGrid(
    rows: LazyPagingItems<DocumentRow>,
    thumbnailLoader: ThumbnailLoader?,
    selection: List<String>,
    busy: Boolean,
    bottomPadding: Dp,
    onOpen: (String) -> Unit,
    onSelectionChange: (ArrayList<String>) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current.density
    AdaptiveMediaGrid(
        modifier = modifier,
        bottomPadding = bottomPadding,
        details = LocalThumbnailTileSettings.current.showDetails,
    ) { layout ->
        val sizePx = layout.cellSizePx(density)
        // Beside the filters the grid has no page margin of its own to match.
        val inset = if (header != null) Modifier.padding(horizontal = layout.headerInset) else Modifier
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { Box(inset) { header() } }
        if (rows.loadState.refresh is LoadState.Loading && rows.itemCount == 0)
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryIndeterminateProgressIndicator(inset) }
        if (rows.loadState.refresh is LoadState.Error)
            item(span = { GridItemSpan(maxLineSpan) }) { Box(inset) { GalleryLoadErrorRow({ rows.retry() }) } }
        items(rows.itemCount, key = rows.itemKey { it.key().saved() }) { index ->
            val row = rows[index]
            if (row == null) MediaGridTilePlaceholder()
            else DocumentTile(
                row = row,
                loader = thumbnailLoader,
                sizePx = sizePx,
                selection = selection,
                enabled = !busy,
                onOpen = onOpen,
                onSelectionChange = onSelectionChange,
            )
        }
        if (rows.loadState.append is LoadState.Loading)
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryIndeterminateProgressIndicator(inset) }
        if (rows.loadState.append is LoadState.Error)
            item(span = { GridItemSpan(maxLineSpan) }) { Box(inset) { GalleryLoadErrorRow({ rows.retry() }) } }
    }
}

/** An action that leaves the photos of servers alone, which says so before it starts. */
private class DeviceOnlyQuestion(val label: String, val onDevice: Int, val onServers: Int, val action: () -> Unit)

/** The most documents one selection can hold; the pages of one PDF. */
internal const val MaxSelectedDocuments = 24

/** [selection] with [id] added or removed. A full selection does not take more. */
internal fun toggledDocument(selection: List<String>, id: String): List<String> = when {
    id in selection -> selection - id
    selection.size < MaxSelectedDocuments -> selection + id
    else -> selection
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentTile(
    row: DocumentRow,
    loader: ThumbnailLoader?,
    sizePx: Int,
    selection: List<String>,
    enabled: Boolean,
    onOpen: (String) -> Unit,
    onSelectionChange: (ArrayList<String>) -> Unit,
) {
    val media = row.media
    val (bitmap, failed) = rememberMediaTilePicture(loader, ThumbnailRequest(row.key(), media.generationModified, sizePx, sizePx))
    val id = row.key().saved()
    val name = media.displayName ?: stringResource(R.string.documents_untitled)
    val category = stringResource((row.category?.let { DocumentCategory.valueOf(it) } ?: DocumentCategory.Suggested).label())
    val isVideo = media.mediaType == 3
    val selected = id in selection
    val selecting = selection.isNotEmpty()
    val canToggle = enabled && (selected || selection.size < MaxSelectedDocuments)
    val open = { onOpen(id) }
    val toggle = { if (canToggle) onSelectionChange(ArrayList(toggledDocument(selection, id))) }
    val description = mediaTileDescription(
        base = "$name, $category",
        isFavorite = media.isFavorite,
        displayName = media.displayName,
        isVideo = isVideo,
        isArchived = row.archived,
        failed = failed,
        onServer = row.key().isServer,
    )
    val selectedPage = if (selected) stringResource(R.string.documents_selected_page, selection.indexOf(id) + 1) else null
    val press = rememberMediaTilePress()
    val hovered by press.source.collectIsHoveredAsState()
    MediaGridTile(
        press = press,
        mediaKey = row.key(),
        kind = if (isVideo) MediaKind.Video else MediaKind.Image,
        title = name,
        displayName = media.displayName,
        isFavorite = media.isFavorite,
        durationMillis = media.durationMillis,
        bitmap = bitmap,
        failed = failed,
        sizePx = sizePx,
        modifier = Modifier
            .testTag("document-tile-$id")
            // Before mediaTileSemantics, which clears everything set after it.
            .semantics {
                // The number on the photo is its page in the PDF.
                if (selectedPage != null) stateDescription = selectedPage
                // A full selection takes no more documents; the ones in it can still be removed.
                if (selecting && !canToggle) disabled()
            }
            .mediaTileSemantics(
                description = description,
                selected = selected,
                selectionMode = selecting,
                onOpen = open,
                onToggleSelection = toggle,
            )
            .combinedClickable(
                interactionSource = press.source,
                indication = press.indication,
                onClick = { if (selecting) toggle() else open() },
                onLongClick = toggle,
            ),
        supportingText = category,
        isArchived = row.archived,
        selected = selected,
        selectionOrder = if (selected) selection.indexOf(id) + 1 else null,
        selecting = selecting && canToggle,
        hovered = hovered && !selecting && canToggle,
        onAffordanceToggle = toggle,
        placeholderIcon = GalleryIcons.Image,
    )
}

@Composable
private fun DocumentImage(row: DocumentRow, loader: ThumbnailLoader?, modifier: Modifier) =
    DocumentImage(row.key(), row.media.generationModified, loader, modifier)

@Composable
internal fun DocumentImage(
    key: MediaKey,
    generation: Long,
    loader: ThumbnailLoader?,
    modifier: Modifier,
) {
    val request = remember(key, generation) { ThumbnailRequest(key, generation, 512, 512) }
    val picture by
        produceState(MediaTilePicture(null), request, loader) {
            value = MediaTilePicture(null)
            try {
                value = MediaTilePicture(loader?.load(request))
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
        val image = picture.bitmap
        if (image == null)
            Box(contentAlignment = Alignment.Center) {
                if (picture.failed) BrokenMediaPlate(isVideo = false)
                else Icon(
                    com.librestatic.lightforge.core.designsystem.GalleryIcons.Image,
                    stringResource(R.string.documents_photo),
                    modifier = Modifier.size(24.dp),
                )
            }
        else
            Image(image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit)
    }
}
