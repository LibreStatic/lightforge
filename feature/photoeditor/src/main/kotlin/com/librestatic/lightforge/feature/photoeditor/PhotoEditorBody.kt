package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/**
 * The photo editor's frame: a canvas that takes the whole window, edge to edge, with the controls over it. See
 * [photoToolsShape] for where the tools go and [photoPlacement] for when they are fixed beside the photo or float.
 *
 * @param keepClear the photo is made smaller instead of letting any control cover it.
 * @param stage the canvas; it gets its own size and where in it to fit the photo, in pixels.
 * @param options the active tool's options; the flag tells whether they are beside the tools, in a narrow panel.
 * @param overlay drawn over everything.
 */
@Composable
internal fun PhotoEditorBody(
    photoAspect: Float?,
    keepClear: Boolean,
    visibility: PhotoToolsVisibility,
    onShowTools: () -> Unit,
    fade: PhotoChromeFade,
    onStageTouch: () -> Unit,
    topRow: @Composable (Modifier) -> Unit,
    zoomControls: @Composable (Modifier) -> Unit,
    notice: @Composable (Modifier) -> Unit,
    stage: @Composable (window: Size, viewport: Rect) -> Unit,
    tools: PhotoToolBarActions,
    options: @Composable (Modifier, sideBySide: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val endIsLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val tokens = PhotoChromeTokens
    BoxWithConstraints(modifier.background(PhotoChromeTokens.Backdrop)) {
        val window = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
        val shape = photoToolsShape(window.width, window.height)
        // The area free of system bars; measured, because the host may already have taken some of them.
        var safe by remember { mutableStateOf<Rect?>(null) }
        var toolsSize by remember(shape) { mutableStateOf(if (shape == PhotoToolsShape.Strip) tokens.StripHeight else tokens.RailWidth) }
        var optionsSize by remember(shape) { mutableStateOf(0.dp) }
        var railOptionsHeight by remember(shape) { mutableStateOf(0.dp) }
        val shortWindow = maxHeight < tokens.ShortWindowHeight
        val safeHeight = safe?.let { with(density) { it.height.toDp() } } ?: maxHeight
        val railTop = if (shortWindow) 0.dp else tokens.TopRowHeight
        val railLabels = safeHeight - railTop >= tokens.RailLabelsMinHeight * density.fontScale
        val railWidth = if (railLabels) tokens.RailWidth else tokens.RailWidthIconsOnly
        val optionsWidth = railOptionsWidth(maxWidth, maxHeight, railWidth, photoAspect)
        val optionsMaxHeight = (maxHeight * tokens.OptionsHeightFraction).coerceIn(tokens.OptionsHeightMin, tokens.OptionsHeightMax)
        val railOptionsMaxHeight = if (shortWindow) maxHeight else maxHeight * 0.6f
        val hidden = visibility == PhotoToolsVisibility.Hidden
        val placement = safe?.let { region ->
            with(density) {
                photoPlacement(
                    window = window,
                    // Crop handles on the very edge of the screen would fight with the system's back gesture.
                    safe = if (keepClear) {
                        Rect(region.left + 16.dp.toPx(), region.top, region.right - 16.dp.toPx(), region.bottom - 8.dp.toPx())
                    } else region,
                    aspect = photoAspect,
                    shape = shape,
                    sizes = PhotoChromeSizes(
                        topRow = tokens.TopRowHeight.toPx(),
                        zoomRow = if (keepClear) 0f else tokens.ZoomRowHeight.toPx(),
                        tools = if (hidden) 0f else toolsSize.toPx(),
                        optionsReserve = when {
                            hidden -> 0f
                            shape == PhotoToolsShape.Strip -> optionsMaxHeight.toPx()
                            else -> optionsWidth.toPx()
                        },
                        options = if (hidden) 0f else optionsSize.toPx(),
                        railOptionsHeight = if (optionsSize > 0.dp && !hidden) railOptionsHeight.toPx() else 0f,
                    ),
                    keepClear = keepClear,
                    endIsLeft = endIsLeft,
                )
            }
        }
        if (placement != null) {
            val viewport by animateRectAsState(placement.viewport, spring(stiffness = 700f), label = "photo-viewport")
            Box(Modifier.fillMaxSize().trackPointersUnderChrome(fade, onStageTouch)) { stage(window, viewport) }
        }
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .onGloballyPositioned { safe = it.boundsInParent() },
        ) {
            val topEnd = if (shape == PhotoToolsShape.Rail && shortWindow && !hidden) railWidth else 0.dp
            topRow(Modifier.align(Alignment.TopStart).padding(end = topEnd).seeThroughWhenUnder(fade, "top"))
            zoomControls(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = GallerySpacing.Sm, top = tokens.TopRowHeight)
                    .seeThroughWhenUnder(fade, "zoom"),
            )
            notice(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(start = GallerySpacing.Lg, end = max(GallerySpacing.Lg, topEnd), top = tokens.TopRowHeight + tokens.ZoomRowHeight),
            )
            PhotoToolsDock(
                shape = shape,
                fixed = placement?.fixed == true,
                actions = tools,
                fade = fade,
                optionsMaxHeight = optionsMaxHeight,
                optionsWidth = optionsWidth,
                railOptionsMaxHeight = railOptionsMaxHeight,
                railWidth = railWidth,
                railTop = railTop,
                railLabels = railLabels,
                onToolsSize = { toolsSize = it },
                onOptionsSize = { optionsSize = it },
                onRailOptionsHeight = { railOptionsHeight = it },
            ) { options(it, shape == PhotoToolsShape.Rail) }
            if (hidden) {
                BringToolsBackButton(
                    tools.selected,
                    onShowTools,
                    Modifier
                        .align(if (shape == PhotoToolsShape.Strip) Alignment.BottomEnd else Alignment.CenterEnd)
                        .padding(GallerySpacing.Lg)
                        .seeThroughWhenUnder(fade, "show"),
                )
            }
        }
        overlay()
    }
}

/** The options' width beside a rail: narrower, down to its minimum, when that is what the photo leaves free. */
internal fun railOptionsWidth(windowWidth: Dp, windowHeight: Dp, railWidth: Dp, photoAspect: Float?): Dp {
    val tokens = PhotoChromeTokens
    val preferred = (windowWidth * tokens.OptionsWidthFraction).coerceIn(tokens.OptionsWidthMin, tokens.OptionsWidthMax)
    if (photoAspect == null) return preferred
    val free = windowWidth - windowHeight * photoAspect - railWidth
    return if (free >= tokens.OptionsWidthMin - 40.dp && free < preferred) free else preferred
}
