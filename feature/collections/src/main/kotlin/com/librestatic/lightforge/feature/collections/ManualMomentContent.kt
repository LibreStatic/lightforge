package com.librestatic.lightforge.feature.collections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalGalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

/** Draft-only UI. The caller owns source revalidation and atomic, idempotent persistence. */
@Composable
fun ManualMomentContent(
    draftId: String,
    sources: List<TimelineMedia>,
    busy: Boolean,
    error: Boolean,
    onCreate: (title: String, orderedKeys: List<MediaKey>, includeSpecialMedia: Boolean, cover: MediaKey) -> Unit,
    onCancel: () -> Unit,
    /** Screenshots and documents among [sources]: listed and saved only while the person includes them. */
    special: Set<MediaKey> = emptySet(),
    /** Kept by the caller so the draft survives the screen being rebuilt, e.g. on unfolding. */
    edits: ManualMomentEdits? = null,
    /** Opens the library to add photos to [sources]; the caller answers through [edits]. */
    onAdd: (() -> Unit)? = null,
    /** Something the person should know about the last photos they added. */
    notice: String? = null,
) {
    val context = LocalContext.current.applicationContext
    val loader = remember(context) {
        ThumbnailLoader.native(context, NativeImageDecoder(context), 16L * 1024 * 1024)
    }
    DisposableEffect(loader) { onDispose { loader.close() } }
    ManualMomentScreen(draftId, sources, busy, error, onCreate, onCancel, special, edits, onAdd = onAdd, notice = notice) { media, size ->
        loader.load(ThumbnailRequest(media.key, media.generationModified, size, size)).asImageBitmap()
    }
}

/** Loads a photo of the draft fitted to a square of the given size in pixels. */
internal typealias ManualMomentImageLoader = suspend (media: TimelineMedia, size: Int) -> ImageBitmap?

/** What the review says and allows, for a new memory or for one that is already saved. */
internal class ManualMomentPurpose(
    val title: String,
    val save: String,
    val error: String,
    /** What the memory is called while its title is empty. */
    val titleHint: String,
    val limit: Int = MaxMemoryPhotos,
    /**
     * A saved memory keeps the screenshots and documents it has even while they are not shown, so
     * they are saved with the rest and only the switch changes.
     */
    val keepsHidden: Boolean = false,
    /** Extra choices of a saved memory, between its title and the switch. */
    val extra: (@Composable (enabled: Boolean) -> Unit)? = null,
)

@Composable
internal fun newMemoryPurpose() = ManualMomentPurpose(
    title = stringResource(R.string.manual_moment_title),
    save = stringResource(R.string.manual_moment_save),
    error = stringResource(R.string.manual_moment_error),
    titleHint = stringResource(R.string.manual_moment_title_hint),
)

const val MaxMemoryPhotos = 120

/** [ManualMomentContent] with the photos coming from [loadImage], so it renders without a library. */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ManualMomentScreen(
    draftId: String,
    sources: List<TimelineMedia>,
    busy: Boolean,
    error: Boolean,
    onCreate: (title: String, orderedKeys: List<MediaKey>, includeSpecialMedia: Boolean, cover: MediaKey) -> Unit,
    onCancel: () -> Unit,
    special: Set<MediaKey> = emptySet(),
    edits: ManualMomentEdits? = null,
    purpose: ManualMomentPurpose = newMemoryPurpose(),
    onAdd: (() -> Unit)? = null,
    notice: String? = null,
    loadImage: ManualMomentImageLoader,
) {
    val own = remember(draftId, edits) { edits ?: ManualMomentEdits() }
    val draft = rememberSaveable(draftId, own, saver = remember(own) { manualMomentEditsSaver(own) }) { own }
    val title = draft.title
    // With nothing else to show, leaving them out would open an empty review.
    val includeSpecial = draft.includeSpecial ?: draft.initialIncludeSpecial ?: (sources.isNotEmpty() && sources.all { it.key in special })
    val order = draft.order ?: sources.map { manualSourceId(it.key) }.distinct()
    var submitting by remember(draftId) { mutableStateOf(false) }
    // A rejected callback may finish before one Compose frame observes busy=true. Include
    // submitting so repeated fast failures (same error=true) cannot strand the draft disabled.
    LaunchedEffect(busy, error, submitting) { if (!busy) submitting = false }
    val working = busy || submitting
    val byId = sources.associateBy { manualSourceId(it.key) }
    val shown = manualMomentShownOrder(order, special.mapTo(mutableSetOf(), ::manualSourceId), includeSpecial)
    val valid = shown.size in 1..purpose.limit && byId.size == sources.size &&
        shown.distinct().size == shown.size && shown.all { id ->
            byId[id]?.let { it.kind == MediaKind.Image && !it.isTrashed } == true
        }
    val cover = manualMomentCover(shown, draft.cover ?: draft.initialCover)
    val choosing = draft.choosingCover && !working && shown.size > 1
    // Tells screen readers which photo became the cover, wherever it was changed from.
    var coverChanged by remember(draftId) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    BackHandler {
        // A system Back dismisses the live keyboard before it can discard this review.
        // Keep this handler installed: falling through can invoke the caller's route Back.
        if (imeVisible) {
            keyboard?.hide()
            focusManager.clearFocus()
        } else if (!busy && !submitting) onCancel()
    }
    val photos = ManualMomentPhotos(
        shown = shown,
        byId = byId,
        enabled = !working,
        loadImage = loadImage,
        cover = cover,
        onMove = { from, to ->
            if (!busy && !submitting) {
                // Reordering never changes the cover, not even the one that was there from the start.
                draft.cover = cover
                draft.order = manualMomentMoved(order, shown, from, to)
                coverChanged = false
            }
        },
        onRemove = { id ->
            if (!busy && !submitting && shown.size > 1) {
                draft.order = order.filterNot { it == id }
                // Not null: that would bring back the cover the memory was saved with.
                if (id == cover) draft.cover = manualMomentCover(shown - id, null)
                coverChanged = id == cover
            }
        },
        onCover = { id ->
            if (!busy && !submitting) {
                coverChanged = id != cover
                draft.cover = id
                draft.choosingCover = false
            }
        },
        onAdd = onAdd?.takeIf { shown.size < purpose.limit },
    )
    val grid = rememberLazyGridState()
    val topBar = @Composable {
        GalleryTopAppBar(
            title = purpose.title,
            navigation = {
                IconButton(onClick = { if (!busy && !submitting) onCancel() }, enabled = !working,
                    modifier = Modifier.testTag("manual-moment-cancel")) {
                    Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.manual_moment_cancel))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
    }
    val coverPane = @Composable { modifier: Modifier ->
        ManualMomentCover(byId[cover], enabled = !working, loadImage = loadImage,
            onChange = if (shown.size > 1) ({
                keyboard?.hide()
                focusManager.clearFocus()
                coverChanged = false
                draft.choosingCover = true
            }) else null,
            modifier = modifier)
    }
    val options = @Composable { modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ManualMomentTitle(title, { if (!busy && !submitting) draft.title = it.take(120) }, enabled = !working,
                hint = purpose.titleHint, modifier = Modifier.fillMaxWidth())
            purpose.extra?.invoke(!working)
            ManualMomentOptions(includeSpecial, { if (!busy && !submitting) { draft.includeSpecial = it; coverChanged = false } }, enabled = !working,
                leftOut = order.size - shown.size)
        }
    }
    val save = @Composable { modifier: Modifier ->
        ManualMomentSave(
            working = working, enabled = !working && valid,
            message = when {
                working -> null
                !error && valid -> null
                shown.isEmpty() -> stringResource(R.string.manual_moment_empty)
                else -> purpose.error
            },
            notice = notice.takeUnless { working },
            onSave = {
                if (!busy && !submitting && valid) {
                    submitting = true
                    draft.choosingCover = false
                    onCreate(title.trim(), (if (purpose.keepsHidden) order else shown).mapNotNull { byId[it]?.key },
                        includeSpecial, checkNotNull(byId[cover]).key)
                }
            },
            modifier = modifier,
            label = purpose.save,
        )
    }
    Surface(
        Modifier.fillMaxSize().testTag("manual-moment-screen").semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        // The keyboard is left out here: it must not change which layout is used, or the title
        // being typed would move to another place and lose the focus.
        val density = LocalDensity.current
        val coverMessage = if (coverChanged && cover != null)
            stringResource(R.string.manual_moment_cover_changed, shown.indexOf(cover) + 1, shown.size) else null
        Box(Modifier.size(1.dp).semantics {
            if (coverMessage != null) { contentDescription = coverMessage; liveRegion = LiveRegionMode.Polite }
        })
        var origin by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))
                .onGloballyPositioned { origin = it.positionInWindow() },
        ) {
            val fold = LocalGalleryAdaptiveLayoutInfo.current?.foldInfo?.let {
                with(density) {
                    it.copy(left = it.left - origin.x.toDp(), right = it.right - origin.x.toDp(),
                        top = it.top - origin.y.toDp(), bottom = it.bottom - origin.y.toDp())
                }
            }
            val layout = manualMomentLayout(maxWidth, maxHeight, fold)
            val width = maxWidth
            val height = maxHeight
            // On a short screen the keyboard leaves room for the title and little else.
            val typingInShortWindow = imeVisible && height < 480.dp
            when (layout.mode) {
                ManualMomentLayoutMode.Single -> Column(Modifier.fillMaxSize().imePadding()) {
                    if (!typingInShortWindow) topBar()
                    ManualMomentPhotoGrid(photos, grid, minTile = 100.dp, bottomPadding = 16.dp,
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                        item("cover", span = { GridItemSpan(maxLineSpan) }) { coverPane(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) }
                        item("options", span = { GridItemSpan(maxLineSpan) }) { options(Modifier.fillMaxWidth().padding(top = 8.dp)) }
                    }
                    if (!typingInShortWindow) save(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
                }
                ManualMomentLayoutMode.TwoPane -> Row(Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.width(layout.leading).fillMaxHeight()) {
                        val coverWidth = maxWidth - 24.dp
                        var fixed by remember { mutableIntStateOf(with(density) { 312.dp.roundToPx() }) }
                        val coverHeight = (height - with(density) { fixed.toDp() })
                            .coerceAtMost(coverWidth * 1.6f).coerceAtLeast(120.dp)
                        val parts = remember { IntArray(3) }
                        fun part(index: Int) = Modifier.onSizeChanged { parts[index] = it.height; if (parts.all { size -> size > 0 }) fixed = parts.sum() }
                        Column(Modifier.fillMaxSize().imePadding()) {
                            if (!typingInShortWindow) Box(part(0)) { topBar() }
                            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 8.dp)) {
                                coverPane(Modifier.fillMaxWidth().height(coverHeight))
                                Box(part(1)) { options(Modifier.fillMaxWidth().padding(top = 12.dp)) }
                            }
                            if (!typingInShortWindow) Box(part(2)) {
                                save(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 12.dp))
                            }
                        }
                    }
                    Spacer(Modifier.width(layout.hinge))
                    ManualMomentPhotoGrid(photos, grid, minTile = if (height < 480.dp) 88.dp else if (width >= 1100.dp) 160.dp else 124.dp, bottomPadding = 16.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp, end = 16.dp))
                }
                ManualMomentLayoutMode.Tabletop -> Column(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().height(layout.leading)) {
                        topBar()
                        coverPane(Modifier.fillMaxWidth().weight(1f).padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
                    }
                    Spacer(Modifier.height(layout.hinge))
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.weight(0.45f).fillMaxHeight().imePadding().padding(start = 16.dp, end = 8.dp)) {
                            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                                options(Modifier.fillMaxWidth().padding(top = 16.dp))
                            }
                            save(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp))
                        }
                        ManualMomentPhotoGrid(photos, grid, minTile = 116.dp, bottomPadding = 16.dp,
                            modifier = Modifier.weight(0.55f).fillMaxHeight().padding(start = 8.dp, end = 16.dp, top = 8.dp))
                    }
                }
            }
        }
    }
    if (choosing && cover != null) ManualMomentCoverSheet(photos, cover, onDismiss = { draft.choosingCover = false })
}

internal fun manualSourceId(key: MediaKey): String = "${key.volumeName}:${key.mediaStoreId}"
