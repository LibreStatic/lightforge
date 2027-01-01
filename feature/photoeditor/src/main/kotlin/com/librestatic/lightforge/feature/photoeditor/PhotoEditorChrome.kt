package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.MediaEditorHistory
import com.librestatic.lightforge.core.designsystem.MediaEditorHistoryButtons
import com.librestatic.lightforge.core.designsystem.sidewaysFade
import kotlinx.coroutines.flow.first

internal object PhotoChromeTokens {
    /**
     * What surrounds the photo, the same in the light and the dark theme: the eye judges the brightness and the
     * colours of a photo against what is next to it, so the surroundings stay neutral (no hue) and never change.
     * Dark grey instead of black keeps the edge of a dark photo visible.
     */
    val Backdrop = Color(0xFF1E1E1E)

    /** Text and progress drawn straight on [Backdrop] (13:1). */
    val OnBackdrop = Color(0xFFE6E6E6)

    val TopRowHeight = 64.dp
    val ZoomRowHeight = 56.dp
    val StripHeight = 72.dp
    val RailWidth = 84.dp
    val RailWidthIconsOnly = 60.dp

    /** Below this height the rail takes the whole side of the screen, next to the top row instead of under it. */
    val ShortWindowHeight = 480.dp

    /** Below this rail height the tools lose their labels. */
    val RailLabelsMinHeight = 560.dp
    const val OptionsHeightFraction = 0.4f
    const val OptionsWidthFraction = 0.36f
    val OptionsHeightMin = 180.dp
    val OptionsHeightMax = 360.dp
    val OptionsWidthMin = 280.dp
    val OptionsWidthMax = 340.dp
    val OptionsStripMaxWidth = 640.dp

    /** Floating controls let a hint of the photo through at rest; text on them keeps its contrast. */
    const val FloatingAlpha = 0.94f

    /** What is left of a control while someone draws under it. */
    const val SeeThroughAlpha = 0.3f
}

/** Knows where the controls are and which of them have a finger under them. */
@Stable
internal class PhotoChromeFade(private val forced: Boolean = false) {
    private val bounds = mutableMapOf<Any, Rect>()
    private var under by mutableStateOf(emptySet<Any>())
    var stageOrigin = Offset.Zero

    fun place(key: Any, rect: Rect) { bounds[key] = rect }
    fun remove(key: Any) { bounds.remove(key) }

    fun onPointers(positions: List<Offset>, margin: Float) {
        val next = controlsUnderPointers(under, bounds, positions.map { it + stageOrigin }, margin)
        if (next != under) under = next
    }

    fun isSeeThrough(key: Any): Boolean = forced || key in under
}

/** Reports the fingers on the stage to [fade] without taking them from the tools. */
internal fun Modifier.trackPointersUnderChrome(fade: PhotoChromeFade, onTouch: () -> Unit): Modifier =
    onGloballyPositioned { fade.stageOrigin = it.positionInRoot() }.pointerInput(fade) {
        val margin = 16.dp.toPx()
        awaitPointerEventScope {
            while (true) {
                val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.filter { it.pressed }
                if (pressed.any { !it.previousPressed }) onTouch()
                fade.onPointers(pressed.map { it.position }, margin)
            }
        }
    }

/** Makes this control see-through, smoothly, while something is drawn or dragged under it. */
internal fun Modifier.seeThroughWhenUnder(fade: PhotoChromeFade, key: Any): Modifier = composed {
    DisposableEffect(fade, key) { onDispose { fade.remove(key) } }
    val alpha by animateFloatAsState(
        if (fade.isSeeThrough(key)) PhotoChromeTokens.SeeThroughAlpha else 1f,
        tween(220),
        label = "photo-chrome-alpha",
    )
    onGloballyPositioned { fade.place(key, it.boundsInRoot()) }.graphicsLayer { this.alpha = alpha }
}

/** Close, undo, redo and save, each on its own container so they read over any photo. */
@Composable
internal fun PhotoEditorTopRow(
    onCancel: () -> Unit,
    onSave: () -> Unit,
    saveEnabled: Boolean,
    history: MediaEditorHistory,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = PhotoChromeTokens.TopRowHeight).padding(horizontal = GallerySpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = onCancel,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.testTag("media-editor-cancel"),
        ) { Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.photo_editor_cancel)) }
        Box(Modifier.weight(1f).padding(horizontal = GallerySpacing.Xs), contentAlignment = Alignment.Center) {
            MediaEditorHistoryButtons(history)
        }
        Button(
            onClick = onSave,
            enabled = saveEnabled,
            // The usual disabled colours are see-through and would be lost over the photo.
            colors = ButtonDefaults.buttonColors(
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier.testTag("photo-editor-save-copy"),
        ) { Text(stringResource(R.string.photo_editor_save_copy), maxLines = 1) }
    }
}

/** The zoom, the two modes and a reset that keeps the mode. Choosing a mode also goes to its position. */
@Composable
internal fun PhotoZoomControls(canvas: PhotoCanvasState, canFill: Boolean, onMode: (fill: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
        Surface(
            shape = CircleShape,
            color = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
            modifier = Modifier.testTag("photo-editor-zoom"),
        ) {
            Text(
                String.format(LocalConfiguration.current.locales[0], "%.1f×", canvas.relativeScale),
                Modifier.padding(horizontal = GallerySpacing.Md, vertical = GallerySpacing.Sm),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
        if (canFill) {
            Surface(shape = CircleShape, color = colors.surfaceContainerHigh, contentColor = colors.onSurface) {
                Row(Modifier.selectableGroup().padding(horizontal = GallerySpacing.Xs)) {
                    ZoomMode(false, canvas.fill, onMode)
                    ZoomMode(true, canvas.fill, onMode)
                }
            }
        }
        FilledTonalIconButton(
            onClick = canvas::reset,
            enabled = !canvas.isAtRest,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                disabledContainerColor = colors.surfaceContainerHighest,
                disabledContentColor = colors.onSurfaceVariant,
            ),
            modifier = Modifier.testTag("photo-editor-zoom-reset"),
        ) {
            Icon(
                GalleryIcons.RotateLeft,
                contentDescription = stringResource(com.librestatic.lightforge.core.designsystem.R.string.editor_zoom_reset),
            )
        }
    }
}

@Composable
private fun ZoomMode(fill: Boolean, current: Boolean, onMode: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val selected = fill == current
    val description = stringResource(
        if (fill) com.librestatic.lightforge.core.designsystem.R.string.media_editor_fill_preview
        else com.librestatic.lightforge.core.designsystem.R.string.media_editor_fit_preview,
    )
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton) { onMode(fill) }
            .testTag(if (fill) "photo-editor-fill-toggle" else "photo-editor-fit-toggle"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(if (fill) R.string.photo_editor_zoom_fill else R.string.photo_editor_zoom_fit),
            Modifier
                .clip(CircleShape)
                .background(if (selected) colors.secondaryContainer else Color.Transparent)
                .padding(horizontal = GallerySpacing.Md, vertical = GallerySpacing.Sm)
                .semantics { contentDescription = description },
            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/** What the strip and the rail need to know. */
internal class PhotoToolBarActions(
    val tabs: List<PhotoEditorTab>,
    val selected: PhotoEditorTab,
    val searchOpen: Boolean,
    val visibility: PhotoToolsVisibility,
    val onSelect: (PhotoEditorTab) -> Unit,
    val onSearch: () -> Unit,
    val onFold: () -> Unit,
)

/** Keeps the shape of the tools visible in the dark theme, whose containers are about as dark as the backdrop. */
@Composable
private fun photoToolsBorder() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

/** The tools along the bottom: search, one scrolling row of tools and the fold button. */
@Composable
internal fun PhotoToolStrip(actions: PhotoToolBarActions, container: Color, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val index = actions.tabs.indexOf(actions.selected)
    BringSelectedToolIntoView(listState, index)
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = container, contentColor = MaterialTheme.colorScheme.onSurface, border = photoToolsBorder()) {
        Row(Modifier.padding(GallerySpacing.Xs), verticalAlignment = Alignment.CenterVertically) {
            SearchToolsButton(actions)
            LazyRow(Modifier.weight(1f).sidewaysFade(listState), listState, contentPadding = PaddingValues(horizontal = GallerySpacing.Xs)) {
                items(actions.tabs, key = { it.name }) { tab ->
                    ToolCell(tab, tab == actions.selected, showLabel = true, { actions.onSelect(tab) }, Modifier.widthIn(min = 60.dp, max = 96.dp))
                }
            }
            FoldToolsButton(actions, towardsEnd = false)
        }
    }
}

/** The tools along the end side of the screen. */
@Composable
internal fun PhotoToolRail(actions: PhotoToolBarActions, showLabels: Boolean, container: Color, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val index = actions.tabs.indexOf(actions.selected)
    BringSelectedToolIntoView(listState, index)
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = container, contentColor = MaterialTheme.colorScheme.onSurface, border = photoToolsBorder()) {
        Column(Modifier.padding(GallerySpacing.Xs), horizontalAlignment = Alignment.CenterHorizontally) {
            SearchToolsButton(actions)
            LazyColumn(Modifier.weight(1f, fill = false), listState, horizontalAlignment = Alignment.CenterHorizontally) {
                items(actions.tabs, key = { it.name }) { tab ->
                    ToolCell(tab, tab == actions.selected, showLabels, { actions.onSelect(tab) }, Modifier.fillMaxWidth())
                }
            }
            FoldToolsButton(actions, towardsEnd = true)
        }
    }
}

/** Scrolls only when the selected tool is not entirely in view, and then puts it in the middle. */
@Composable
private fun BringSelectedToolIntoView(listState: LazyListState, index: Int) {
    LaunchedEffect(index) {
        if (index < 0) return@LaunchedEffect
        val layout = snapshotFlow { listState.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        val extent = layout.viewportEndOffset - layout.viewportStartOffset
        when {
            item == null -> listState.animateScrollToItem(index, -extent / 3)
            item.offset < 0 || item.offset + item.size > layout.viewportEndOffset ->
                listState.animateScrollBy(item.offset + item.size / 2f - extent / 2f)
        }
    }
}

@Composable
private fun SearchToolsButton(actions: PhotoToolBarActions) {
    IconButton(
        onClick = actions.onSearch,
        shapes = IconButtonDefaults.shapes(),
        colors = if (actions.searchOpen) IconButtonDefaults.filledTonalIconButtonColors() else IconButtonDefaults.iconButtonColors(),
        modifier = Modifier.testTag("photo-tool-search"),
    ) { Icon(GalleryIcons.Search, contentDescription = stringResource(R.string.photo_editor_search_tools)) }
}

@Composable
private fun FoldToolsButton(actions: PhotoToolBarActions, towardsEnd: Boolean) {
    val hidesOptions = actions.visibility == PhotoToolsVisibility.Open
    IconButton(onClick = actions.onFold, shapes = IconButtonDefaults.shapes(), modifier = Modifier.testTag("photo-tools-fold")) {
        Icon(
            if (towardsEnd) GalleryIcons.ChevronForward else GalleryIcons.ExpandMore,
            contentDescription = stringResource(if (hidesOptions) R.string.photo_editor_hide_options else R.string.photo_editor_hide_tools),
        )
    }
}

@Composable
private fun ToolCell(tab: PhotoEditorTab, selected: Boolean, showLabel: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val label = tabLabel(tab)
    Surface(
        selected = selected,
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .heightIn(min = if (showLabel) 56.dp else 48.dp)
            .testTag("photo-editor-tab-${tab.name.lowercase()}")
            .semantics { role = Role.Tab },
    ) {
        Column(
            Modifier.padding(horizontal = GallerySpacing.Xs, vertical = GallerySpacing.Xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(tab.icon, contentDescription = label.takeUnless { showLabel })
            if (showLabel) {
                Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The controls over the canvas, already inside the area free of system bars. */
@Composable
internal fun BoxScope.PhotoToolsDock(
    shape: PhotoToolsShape,
    fixed: Boolean,
    actions: PhotoToolBarActions,
    fade: PhotoChromeFade,
    optionsMaxHeight: Dp,
    optionsWidth: Dp,
    railOptionsMaxHeight: Dp,
    railWidth: Dp,
    /** Space above the rail's own top: the top row, or nothing in a short window. */
    railTop: Dp,
    railLabels: Boolean,
    onToolsSize: (Dp) -> Unit,
    onOptionsSize: (Dp) -> Unit,
    onRailOptionsHeight: (Dp) -> Unit,
    options: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val container = MaterialTheme.colorScheme.surfaceContainer.let { if (fixed) it else it.copy(alpha = PhotoChromeTokens.FloatingAlpha) }
    val showOptions = actions.searchOpen || actions.visibility == PhotoToolsVisibility.Open
    val panel: @Composable (Modifier) -> Unit = { panelModifier ->
        DisposableEffect(Unit) { onDispose { onOptionsSize(0.dp) } }
        Surface(
            panelModifier.seeThroughWhenUnder(fade, "options").testTag("photo-editor-options"),
            shape = MaterialTheme.shapes.extraLarge,
            color = container,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = photoToolsBorder(),
        ) { options(Modifier) }
    }
    AnimatedVisibility(
        visible = actions.visibility != PhotoToolsVisibility.Hidden,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.matchParentSize(),
    ) {
        if (shape == PhotoToolsShape.Strip) {
            Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
                Column(
                    Modifier.padding(horizontal = GallerySpacing.Sm).padding(top = PhotoChromeTokens.TopRowHeight, bottom = GallerySpacing.Xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (showOptions) {
                        panel(
                            Modifier
                                .weight(1f, fill = false)
                                .widthIn(max = PhotoChromeTokens.OptionsStripMaxWidth)
                                .fillMaxWidth()
                                .heightIn(max = optionsMaxHeight)
                                .onGloballyPositioned { onOptionsSize(with(density) { it.size.height.toDp() }) }
                                .padding(bottom = GallerySpacing.Xs),
                        )
                    }
                    PhotoToolStrip(
                        actions,
                        container,
                        Modifier
                            .widthIn(max = PhotoChromeTokens.OptionsStripMaxWidth)
                            .fillMaxWidth()
                            .onGloballyPositioned { onToolsSize(with(density) { it.size.height.toDp() } + GallerySpacing.Xs) }
                            .seeThroughWhenUnder(fade, "tools"),
                    )
                }
            }
        } else {
            Row(
                Modifier.fillMaxSize().imePadding().padding(end = GallerySpacing.Xs, bottom = GallerySpacing.Xs),
                horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Xs, Alignment.End),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (showOptions) {
                    LaunchedEffect(optionsWidth) { onOptionsSize(optionsWidth) }
                    panel(
                        Modifier
                            .padding(top = PhotoChromeTokens.TopRowHeight)
                            // Over the photo a long list scrolls in part of the height; beside it, it can have all.
                            .heightIn(max = if (fixed) Dp.Unspecified else railOptionsMaxHeight)
                            .onGloballyPositioned { onRailOptionsHeight(with(density) { it.size.height.toDp() } + GallerySpacing.Xs) }
                            .width(optionsWidth - GallerySpacing.Xs),
                    )
                }
                Box(Modifier.fillMaxHeight().padding(top = railTop), contentAlignment = Alignment.Center) {
                    LaunchedEffect(railWidth) { onToolsSize(railWidth) }
                    PhotoToolRail(
                        actions,
                        railLabels,
                        container,
                        Modifier.width(railWidth - GallerySpacing.Xs).seeThroughWhenUnder(fade, "tools"),
                    )
                }
            }
        }
    }
}

/** The one button left when the tools are hidden; it carries the active tool's icon. */
@Composable
internal fun BringToolsBackButton(tab: PhotoEditorTab, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = modifier.size(56.dp).testTag("photo-tools-show"),
    ) { Icon(tab.icon, contentDescription = stringResource(R.string.photo_editor_show_tools)) }
}
