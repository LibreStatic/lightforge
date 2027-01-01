package com.librestatic.lightforge.feature.collections

import android.content.ClipData
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorRow
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorState
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.DocumentCategory
import com.librestatic.lightforge.core.data.GalleryDocumentRepository
import com.librestatic.lightforge.core.database.DocumentRow
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem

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

internal fun showDocumentsAnalysisPrompt(category: DocumentCategory, query: String, loadedEmpty: Boolean, hasExcluded: Boolean?) =
    category == DocumentCategory.All && query.isEmpty() && loadedEmpty && hasExcluded == false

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
    resumesOtherAnalysis: Boolean = false,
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DocumentCategory.entries.forEach { filter ->
                FilterChip(
                    selected = category == filter,
                    onClick = { categoryName = filter.name },
                    label = { Text(stringResource(filter.label())) },
                )
            }
        }
        Text(
            stringResource(R.string.documents_selection_hint),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 6.dp),
        )
    }
    val loadedEmpty = rows.itemCount == 0 && rows.loadState.refresh is LoadState.NotLoading
    // All deliberately omits excluded items. Keep the filters reachable until we know both lists are empty.
    val hasExcluded = if (category == DocumentCategory.All && query.isEmpty() && loadedEmpty) {
        val excluded = remember(repository) { repository.pages(DocumentCategory.Excluded, "") }.collectAsLazyPagingItems()
        if (excluded.loadState.refresh is LoadState.NotLoading) excluded.itemCount > 0 else null
    } else null
    val noDocumentsAtAll = showDocumentsAnalysisPrompt(category, query, loadedEmpty, hasExcluded)
    val noDocumentsState: @Composable (Modifier) -> Unit = { m ->
        val text = documentsEmptyStatusText(analysis)
        val action = when (analysis) {
            DocumentsAnalysisStatus.NotStarted -> onStartAnalysis
            DocumentsAnalysisStatus.Paused -> onResumeAnalysis
            DocumentsAnalysisStatus.Running -> null
        }
        val message = stringResource(text.body)
        val body = if (action != null && resumesOtherAnalysis) {
            message + " " + stringResource(R.string.documents_none_other_analysis)
        } else message
        BoxWithConstraints(m.testTag("documents-empty")) {
            GalleryEmptyState(
                title = stringResource(R.string.documents_none_title),
                body = body,
                icon = GalleryIcons.Description,
                hero = true,
                actionLabel = if (action != null) text.actionLabel?.let { stringResource(it) } else null,
                onAction = action,
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            )
        }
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
                }
            }
        }
    }
    val selectionBarVisible = focused == null && selection.isNotEmpty()
    val selectionBar: @Composable BoxScope.() -> Unit = {
        if (selectionBarVisible) {
            val pdfLabel = stringResource(R.string.documents_prepare_pdf, selection.size)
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
                                mutate {
                                    onPdf(repository.pdfKeys(selection.map { it.mediaKey() }))
                                    selection = arrayListOf()
                                }
                            },
                            enabled = !busy,
                            testTag = "documents-create-pdf",
                        ),
                        onCreateMemory?.let { create ->
                            com.librestatic.lightforge.core.designsystem.GallerySelectionAction(
                                label = momentLabel,
                                icon = GalleryIcons.AutoAwesome,
                                onClick = { create(selection.map { it.mediaKey() }) },
                                enabled = !busy && selection.size in 1..120,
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
        snackbarHost = { SnackbarHost(snackbar) },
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
                        modifier = Modifier.weight(1f).fillMaxWidth(),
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
        Column(Modifier.weight(1f).fillMaxWidth().widthIn(max = 1200.dp).padding(horizontal = 16.dp)) {
            if (focused == null) {
                val stateOnly = rows.itemCount == 0 &&
                    (rows.loadState.refresh is LoadState.Error || rows.loadState.refresh is LoadState.NotLoading)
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
                    modifier = Modifier.weight(1f),
                    header = { Column { controls() } },
                )
            } else {
                val row = detail
                if (row == null)
                    Text(stringResource(R.string.documents_unavailable), Modifier.padding(16.dp))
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
                                scope.launch { snackbar.showSnackbar(copied) }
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
 * The documents list as the shared media grid: square thumbnails, name and category underneath.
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
    com.librestatic.lightforge.core.designsystem.AdaptiveMediaGrid(
        modifier = modifier,
        // The pane supplies both margins. Keep column widths stable while pages load.
        edgePadding = 0.dp,
        minCellSize = DocumentMinCellSize,
        gridModifier = Modifier.testTag("documents-list"),
        bottomPadding = bottomPadding,
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        if (rows.loadState.refresh is LoadState.Loading && rows.itemCount == 0)
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryIndeterminateProgressIndicator() }
        if (rows.loadState.refresh is LoadState.Error)
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryLoadErrorRow({ rows.retry() }) }
        items(rows.itemCount, key = rows.itemKey { it.key().saved() }) { index ->
            rows[index]?.let { row ->
                val id = row.key().saved()
                val name = row.media.displayName ?: stringResource(R.string.documents_untitled)
                Card(
                    onClick = { onOpen(id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Box {
                        DocumentImage(
                            row,
                            thumbnailLoader,
                            Modifier.fillMaxWidth().aspectRatio(1f),
                        )
                        val selectionBackground = MaterialTheme.colorScheme.surface
                        Checkbox(
                            checked = id in selection,
                            enabled = !busy && (id in selection || selection.size < 24),
                            onCheckedChange = { selected ->
                                onSelectionChange(ArrayList(if (selected) selection + id else selection - id))
                            },
                            modifier = Modifier.align(Alignment.TopStart)
                                .drawBehind { drawCircle(selectionBackground, radius = 16.dp.toPx()) }
                                .semantics { contentDescription = name },
                        )
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource((row.category?.let { DocumentCategory.valueOf(it) } ?: DocumentCategory.Suggested).label()) +
                                if (row.archived) " · " + stringResource(R.string.documents_archived) else "",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
        if (rows.loadState.append is LoadState.Loading)
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryIndeterminateProgressIndicator() }
        if (rows.loadState.append is LoadState.Error)
            item(span = { GridItemSpan(maxLineSpan) }) { GalleryLoadErrorRow({ rows.retry() }) }
    }
}

/** Documents carry a name and a category, so their cells are wider than a photo thumbnail. */
private val DocumentMinCellSize = 150.dp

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
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, request, loader) {
            value = null
            try {
                value = loader?.load(request)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
    Surface(
        modifier,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        val image = bitmap
        if (image == null)
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    com.librestatic.lightforge.core.designsystem.GalleryIcons.Image,
                    stringResource(R.string.documents_photo),
                    modifier = Modifier.size(24.dp),
                )
            }
        else
            Image(image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit)
    }
}
