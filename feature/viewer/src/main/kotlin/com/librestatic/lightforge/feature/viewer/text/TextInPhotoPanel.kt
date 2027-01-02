package com.librestatic.lightforge.feature.viewer.text

import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.textselect.ViewerTextRecognizer
import com.librestatic.lightforge.feature.viewer.textselect.fitCenterRect
import com.librestatic.lightforge.feature.viewer.textselect.recognitionBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val CopiedNoticeMillis = 2_000L
private const val CopiedValueMillis = 1_500L
private val BlockOutset = 4.dp
private val ValuesMaxHeight = 144.dp
private val BackButtonSpace = 56.dp

/**
 * The recognized text laid over a view of [drawable]: blocks you can pick on the photo, the values worth
 * copying, and Copy, Share and Search that act on the pick (or on all of the text when nothing is picked).
 * [text] is the fallback when the photo cannot be read again for positions.
 */
@Composable
internal fun TextInPhotoPanel(
    text: String,
    drawable: Drawable?,
    recognizer: ViewerTextRecognizer?,
    onDismiss: () -> Unit,
    onSearch: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(drawable) { drawable?.let { runCatching { recognitionBitmap(it) }.getOrNull() } }
    val fallback = remember(text) { blocksFromPlainText(text) }
    // The positions of an earlier decode stay until the sharper one is read; another photo closes the panel first.
    var positioned by remember { mutableStateOf<List<TextBlock>?>(null) }
    LaunchedEffect(bitmap, recognizer) {
        if (bitmap == null || recognizer == null) return@LaunchedEffect
        val read = try {
            groupTextBlocks(recognizer(bitmap)).takeIf { it.isNotEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        positioned = read ?: positioned
    }
    TextInPhotoContent(
        photo = remember(bitmap) { bitmap?.asImageBitmap() },
        blocks = positioned ?: fallback,
        onDismiss = onDismiss,
        onSearch = onSearch,
        modifier = modifier,
    )
}

@Stable
internal class PanelState {
    var selected by mutableStateOf(emptySet<Int>())
        private set

    /** The last non-empty pick count, so the "N selected" bar keeps its number while it fades out. */
    var shownCount by mutableIntStateOf(0)
        private set
    var copiedValue by mutableStateOf<String?>(null)
    var copiedTick by mutableIntStateOf(0)
    var noticeTick by mutableIntStateOf(0)
    private var blocks = emptyList<TextBlock>()

    /** Takes the blocks now shown, carrying the pick over when positioned blocks replace the text-only ones. */
    fun adopt(next: List<TextBlock>) {
        val previous = blocks
        blocks = next
        if (previous != next && selected.isNotEmpty()) set(remapSelection(previous, next, selected))
    }

    fun set(ids: Set<Int>) {
        selected = ids
        if (ids.isNotEmpty()) shownCount = ids.size
    }

    fun toggle(id: Int) = set(if (id in selected) selected - id else selected + id)
}

internal class PanelActions(
    val copy: () -> Unit,
    val copyValue: (String) -> Unit,
    val share: () -> Unit,
    val search: (() -> Unit)?,
    val selectAll: () -> Unit,
    val copyOneLine: () -> Unit,
)

/**
 * The stateless body of [TextInPhotoPanel]; debug previews feed it fake blocks over a sample photo.
 * It opens with the photo where the viewer had it and eases it into place while the panel slides in, and
 * [onDismiss] runs once the reverse has finished.
 */
@Composable
internal fun TextInPhotoContent(
    photo: ImageBitmap?,
    blocks: List<TextBlock>,
    onDismiss: () -> Unit,
    onSearch: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
    confirmCopy: Boolean = !PlatformConfirmsCopy,
) {
    val reducedMotion = rememberGalleryReducedMotion()
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        TextInPhotoBody(photo, blocks, onDismiss, onSearch, modifier, confirmCopy)
    }
}

@Composable
private fun TextInPhotoBody(
    photo: ImageBitmap?,
    blocks: List<TextBlock>,
    onDismiss: () -> Unit,
    onSearch: ((String) -> Unit)?,
    modifier: Modifier,
    confirmCopy: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The pick and the reading state live above the arrangement, so folding, unfolding or rotating keeps them.
    val state = remember { PanelState() }
    remember(blocks) { Snapshot.withoutReadObservation { state.adopt(blocks) } }
    val values = remember(blocks) { detectValues(blocks.joinToString("\n") { it.text }) }
    var reading by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var noticeShown by remember { mutableStateOf(false) }

    val enter = remember { Animatable(0f) }
    val enterAnim = spatialSpec<Float>()
    val exitAnim = exitSpec<Float>()
    LaunchedEffect(Unit) { enter.animateTo(1f, enterAnim) }
    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            enter.animateTo(0f, exitAnim)
            onDismiss()
        }
    }
    // One value drives the compact panel's height, and the photo's frame follows the same function, so the two can
    // never disagree. It always animates from wherever it is, so a quick second tap turns around smoothly.
    val readingFraction = remember { Animatable(0f) }
    val readingAnim = spatialSpec<Float>()
    LaunchedEffect(reading) { readingFraction.animateTo(if (reading) 1f else 0f, readingAnim) }
    val stripShown by animateFloatAsState(
        if (!reading || state.selected.isNotEmpty()) 1f else 0f,
        spatialSpec(),
        label = "stripShown",
    )
    var collapsedPanelPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.noticeTick) {
        if (state.noticeTick == 0) return@LaunchedEffect
        noticeShown = true
        delay(CopiedNoticeMillis)
        noticeShown = false
    }
    LaunchedEffect(state.copiedTick) {
        if (state.copiedTick == 0) return@LaunchedEffect
        delay(CopiedValueMillis)
        state.copiedValue = null
    }

    val actionText = textOfBlocks(blocks, state.selected)
    fun copy(value: String) {
        copyText(context, value)
        if (confirmCopy) state.noticeTick++
    }
    val actions = PanelActions(
        copy = { copy(actionText) },
        // The chip itself says "Copied", so a value copy never raises the bottom notice as well.
        copyValue = { value ->
            copyText(context, value)
            state.copiedValue = value
            state.copiedTick++
        },
        share = { shareText(context, actionText) },
        search = onSearch?.let { search -> { close(); search(searchQueryFor(actionText)) } },
        selectAll = { state.set(blocks.mapTo(mutableSetOf()) { it.id }) },
        copyOneLine = { copy(actionText.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" ")) },
    )
    fun back() {
        if (closing) return
        if (reading) reading = false else close()
    }
    BackHandler(enabled = !closing) { back() }
    // The panel takes the keyboard and keeps it, so keys never act on the viewer or its controls behind it.
    val panelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { panelFocus.requestFocus() } }

    val scrim = MaterialTheme.colorScheme.scrim
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .drawBehind { drawRect(scrim.copy(alpha = enter.value)) }
            .pointerInput(Unit) { detectTapGestures { } }
            .focusRequester(panelFocus)
            .focusProperties { onExit = { cancelFocusChange() } }
            .onKeyEvent { event ->
                if (event.key != Key.Escape) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) back()
                true
            }
            .focusable()
            .testTag("viewerTextPanel"),
    ) {
        val density = LocalDensity.current
        val full = Rect(0f, 0f, with(density) { maxWidth.toPx() }, with(density) { maxHeight.toPx() })
        val topInset = WindowInsets.safeDrawing.getTop(density).toFloat()
        val direction = LocalLayoutDirection.current
        val rightToLeft = direction == LayoutDirection.Rtl
        val startInset =
            if (rightToLeft) WindowInsets.safeDrawing.getRight(density, direction) else WindowInsets.safeDrawing.getLeft(density, direction)
        // The back button of this panel and the space around it, which the photo must not reach under.
        val backBottom = topInset + with(density) { BackButtonSpace.toPx() }
        val backWidth = startInset + with(density) { BackButtonSpace.toPx() }
        val aspect = photo?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }
        val plan = textPanelPlan(full.width, full.height, aspect, density.density, topInset)
        val panelSizeDp = with(density) { plan.panelSize.toDp() }
        val collapsedFallback = full.height * 0.28f
        val showList by remember { derivedStateOf { reading || readingFraction.value > 0f } }

        when (plan.layout) {
            TextPanelLayout.Compact -> Box(Modifier.fillMaxSize()) {
                PanelSurface(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    enter = { enter.value },
                    vertical = true,
                    padded = false,
                ) {
                    CompactPanelLayout(
                        windowHeight = full.height,
                        reading = { readingFraction.value },
                        stripShown = { stripShown },
                        onCollapsed = { if (it != collapsedPanelPx) collapsedPanelPx = it },
                        header = { PanelHeader(trailing = { ShowTextToggle(reading) { reading = !reading } }) },
                        strip = { StripContent(stripFor(state.selected.isNotEmpty(), values), values, state, actions) },
                        list = { if (showList) ReadingList(blocks, state, Modifier.fillMaxSize()) },
                        notice = { CopiedNotice(noticeShown) },
                        actionBar = { ActionBar(actions, Modifier.padding(top = 12.dp).fillMaxWidth()) },
                    )
                }
            }
            TextPanelLayout.Landscape -> Box(Modifier.fillMaxSize()) {
                var tab by remember { mutableIntStateOf(0) }
                val activeTab = if (values.isEmpty()) 0 else tab
                val crossfade = effectsSpec<Float>()
                PanelSurface(
                    Modifier.align(Alignment.CenterEnd).width(panelSizeDp).fillMaxHeight(),
                    enter = { enter.value },
                    vertical = false,
                ) {
                    PanelHeader()
                    Reveal(values.isNotEmpty()) {
                        PrimaryTabRow(
                            selectedTabIndex = activeTab,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Tab(activeTab == 0, { tab = 0 }, Modifier.testTag("viewerTextTabText"), text = { Text(stringResource(R.string.viewer_detected_text_tab_text)) })
                            Tab(activeTab == 1, { tab = 1 }, Modifier.testTag("viewerTextTabValues"), text = { Text(stringResource(R.string.viewer_detected_text_tab_values)) })
                        }
                    }
                    Reveal(state.selected.isNotEmpty()) { SelectionBar(state) }
                    Box(Modifier.weight(1f).padding(top = 12.dp)) {
                        AnimatedContent(
                            activeTab,
                            Modifier.fillMaxSize(),
                            transitionSpec = { ContentTransform(fadeIn(crossfade), fadeOut(crossfade)) },
                            label = "textTabs",
                        ) { target ->
                            if (target == 0) {
                                ReadingList(blocks, state, Modifier.fillMaxSize())
                            } else {
                                Box(Modifier.verticalScroll(rememberScrollState())) { ValuesStrip(values, state, actions, scrolling = false) }
                            }
                        }
                    }
                    CopiedNotice(noticeShown)
                    ActionBar(actions, Modifier.padding(top = 12.dp).fillMaxWidth())
                }
            }
            TextPanelLayout.Expanded -> Box(Modifier.fillMaxSize()) {
                PanelSurface(
                    Modifier.align(Alignment.CenterEnd).width(panelSizeDp).fillMaxHeight(),
                    enter = { enter.value },
                    vertical = false,
                ) { FullPanelContent(blocks, values, state, actions, noticeShown, scrollValues = false) }
            }
            TextPanelLayout.Stacked -> Box(Modifier.fillMaxSize()) {
                PanelSurface(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panelSizeDp),
                    enter = { enter.value },
                    vertical = true,
                ) { FullPanelContent(blocks, values, state, actions, noticeShown, scrollValues = true) }
            }
        }
        // The photo is composed after the panel so that, in the compact layout, it reads the panel's height from
        // this same layout pass instead of the previous frame.
        PhotoLayer(
            photo = photo,
            blocks = blocks,
            state = state,
            frame = {
                val whole = photoFrameFor(plan, full.width, full.height, topInset, rightToLeft)
                    ?: compactPhotoFrame(
                        full.width,
                        full.height,
                        compactPanelHeight(full.height, if (collapsedPanelPx > 0f) collapsedPanelPx else collapsedFallback, readingFraction.value),
                    )
                val target = photoFrameClearOfBack(whole, aspect, full.width, backWidth, backBottom, rightToLeft)
                lerp(full, target, enter.value)
            },
            progress = { enter.value },
        )
        IconButton(
            onClick = ::close,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))
                .padding(8.dp)
                .graphicsLayer { alpha = enter.value }
                .testTag("viewerTextClose"),
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.viewer_detected_text_close))
        }
    }
}

/** The text always in view: the values, the pick, the whole text and the actions, in a panel of a fixed size. */
@Composable
private fun ColumnScope.FullPanelContent(
    blocks: List<TextBlock>,
    values: List<DetectedValue>,
    state: PanelState,
    actions: PanelActions,
    noticeShown: Boolean,
    scrollValues: Boolean,
) {
    PanelHeader()
    // Under the photo the text needs the height, so the values stay on one row that scrolls sideways.
    // While something is picked the pick bar takes the values' place there, as in the compact panel.
    Reveal(values.isNotEmpty() && !(scrollValues && state.selected.isNotEmpty())) {
        if (scrollValues) {
            ValuesStrip(values, state, actions, scrolling = true)
        } else {
            // Room for two rows of chips; the rest scroll into view, so the text keeps most of the panel.
            Box(Modifier.heightIn(max = ValuesMaxHeight).verticalScroll(rememberScrollState())) {
                ValuesStrip(values, state, actions, scrolling = false)
            }
        }
    }
    Reveal(state.selected.isNotEmpty()) { SelectionBar(state) }
    Box(Modifier.weight(1f).padding(top = 12.dp)) { ReadingList(blocks, state, Modifier.fillMaxSize()) }
    CopiedNotice(noticeShown)
    ActionBar(actions, Modifier.padding(top = 12.dp).fillMaxWidth())
}

/**
 * The container of every arrangement. It slides in from the bottom ([vertical]) or from the right and fades in
 * with the enter progress. The caller fixes its size; nothing here lets content decide how big the panel is.
 */
@Composable
private fun PanelSurface(
    modifier: Modifier,
    enter: () -> Float,
    vertical: Boolean,
    padded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The side panel sits at the end edge, so it slides in from the left one in right-to-left layouts.
    val sideSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = if (vertical) RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) else RoundedCornerShape(topStart = 0.dp),
        modifier = modifier.graphicsLayer {
            if (vertical) translationY = (1f - enter()) * size.height else translationX = sideSign * (1f - enter()) * size.width
            alpha = enter()
        },
    ) {
        // The compact layout measures and places its own padding; the others pad here.
        Column(
            if (padded) {
                Modifier.windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        if (vertical) WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        else WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End,
                    ),
                ).padding(horizontal = 16.dp, vertical = 12.dp)
            } else {
                Modifier
            },
        ) { content() }
    }
}

/**
 * The compact panel. Its height is always set from [compactPanelMetrics]: the closed height measured from its own
 * parts, opened by the reading fraction. The list gets whatever is left, so it can never decide the panel's size, and
 * the values strip folds away by the same kind of fraction. Anchoring: header on top, the action bar at the bottom.
 */
@Composable
private fun CompactPanelLayout(
    windowHeight: Float,
    reading: () -> Float,
    stripShown: () -> Float,
    onCollapsed: (Float) -> Unit,
    header: @Composable () -> Unit,
    strip: @Composable () -> Unit,
    list: @Composable () -> Unit,
    notice: @Composable () -> Unit,
    actionBar: @Composable () -> Unit,
) {
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal).asPaddingValues()
    val stripNatural = remember { IntArray(1) }
    Layout(
        contents = listOf(
            { Box { header() } },
            {
                // Measured at its natural height (reported through [stripNatural]) but laid out folded by [stripShown].
                Box(
                    Modifier
                        .graphicsLayer { alpha = stripShown() }
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                            stripNatural[0] = placeable.height
                            val shown = (placeable.height * stripShown().coerceIn(0f, 1f)).roundToInt()
                            layout(placeable.width, shown) { placeable.place(0, 0) }
                        },
                ) { Box(Modifier.padding(top = 12.dp)) { strip() } }
            },
            { Box(Modifier.padding(top = 12.dp)) { list() } },
            { Box { notice() } },
            { Box { actionBar() } },
        ),
    ) { measurables, constraints ->
        // Children are placed at absolute coordinates, so the sides are left and right rather than start and end.
        val padLeft = 16.dp.toPx() + insets.calculateLeftPadding(layoutDirection).toPx()
        val padRight = 16.dp.toPx() + insets.calculateRightPadding(layoutDirection).toPx()
        val padTop = 12.dp.toPx()
        val padBottom = 12.dp.toPx() + insets.calculateBottomPadding().toPx()
        val innerWidth = (constraints.maxWidth - padLeft - padRight).roundToInt().coerceAtLeast(0)
        val loose = Constraints(maxWidth = innerWidth)
        val headerPlaceable = measurables[0].first().measure(loose)
        val stripPlaceable = measurables[1].first().measure(loose)
        val noticePlaceable = measurables[3].first().measure(loose)
        val actionsPlaceable = measurables[4].first().measure(loose)
        val metrics = compactPanelMetrics(
            windowHeight = windowHeight,
            header = headerPlaceable.height.toFloat(),
            stripNatural = stripNatural[0].toFloat(),
            notice = noticePlaceable.height.toFloat(),
            actions = actionsPlaceable.height.toFloat(),
            verticalPadding = padTop + padBottom,
            reading = reading(),
            stripShown = stripShown(),
        )
        onCollapsed(metrics.collapsed)
        val total = metrics.panel.roundToInt().coerceIn(0, constraints.maxHeight)
        val listPlaceable = measurables[2].first().measure(Constraints.fixed(innerWidth, metrics.list.roundToInt().coerceAtLeast(0)))
        val x = padLeft.roundToInt()
        layout(constraints.maxWidth, total) {
            var y = padTop.roundToInt()
            headerPlaceable.place(x, y)
            y += headerPlaceable.height
            stripPlaceable.place(x, y)
            y += stripPlaceable.height
            listPlaceable.place(x, y)
            val bottom = total - padBottom.roundToInt()
            actionsPlaceable.place(x, bottom - actionsPlaceable.height)
            noticePlaceable.place(x, bottom - actionsPlaceable.height - noticePlaceable.height)
        }
    }
}

@Composable
private fun PanelHeader(trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.TextFields, contentDescription = null, Modifier.size(24.dp))
        Text(
            stringResource(R.string.viewer_detected_text_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
private fun ShowTextToggle(reading: Boolean, onClick: () -> Unit) {
    TextButton(onClick, Modifier.testTag("viewerTextToggle")) {
        Text(stringResource(if (reading) R.string.viewer_detected_text_hide else R.string.viewer_detected_text_show))
        Icon(if (reading) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, contentDescription = null, Modifier.size(18.dp))
    }
}

/**
 * The photo and its block outlines, drawn over the whole window and placed by [frame] (in window pixels).
 * The frame starts as the whole window, where the viewer shows the photo, and ends on the photo area of the
 * layout, so the photo glides there instead of jumping.
 */
@Composable
private fun PhotoLayer(
    photo: ImageBitmap?,
    blocks: List<TextBlock>,
    state: PanelState,
    frame: () -> Rect,
    progress: () -> Float,
) {
    if (photo == null) return
    Layout(
        content = { PhotoWithBlocks(photo, blocks, state, progress) },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val rect = frame()
        val placeable = measurables.first().measure(
            Constraints.fixed(rect.width.roundToInt().coerceAtLeast(0), rect.height.roundToInt().coerceAtLeast(0)),
        )
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(IntOffset(rect.left.roundToInt(), rect.top.roundToInt())) }
    }
}

/** The photo with each block outlined; tapping a block picks it or lets it go. */
@Composable
private fun PhotoWithBlocks(photo: ImageBitmap, blocks: List<TextBlock>, state: PanelState, progress: () -> Float) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        Image(
            bitmap = photo,
            contentDescription = stringResource(R.string.viewer_detected_text_photo),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        val rect = fitCenterRect(
            photo.width.toFloat(),
            photo.height.toFloat(),
            IntSize(with(density) { maxWidth.roundToPx() }, with(density) { maxHeight.roundToPx() }),
        )
        val outset = with(density) { BlockOutset.toPx() }
        // The outlines fade in as the photo settles, so they never swim over a half-sized photo.
        // The boxes are positions on the photo, which does not mirror in right-to-left layouts.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress() }, contentAlignment = AbsoluteAlignment.TopLeft) {
            blocks.forEach { block ->
                val box = block.box ?: return@forEach
                val left = rect.left + box.left * rect.width - outset
                val top = rect.top + box.top * rect.height - outset
                val width = (box.right - box.left) * rect.width + 2 * outset
                val height = (box.bottom - box.top) * rect.height + 2 * outset
                BlockOverlay(
                    block = block,
                    selected = block.id in state.selected,
                    onToggle = { state.toggle(block.id) },
                    modifier = Modifier
                        .absoluteOffset { IntOffset(left.roundToInt(), top.roundToInt()) }
                        .size(with(density) { width.toDp() }, with(density) { height.toDp() }),
                )
            }
        }
    }
}
