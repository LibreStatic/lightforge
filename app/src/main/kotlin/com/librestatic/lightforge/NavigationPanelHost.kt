package com.librestatic.lightforge

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryNavItem
import com.librestatic.lightforge.core.designsystem.GalleryNavigationPanel
import com.librestatic.lightforge.core.designsystem.GalleryNavigationPanelDefaults
import com.librestatic.lightforge.core.designsystem.LocalNavigationPanelSpace
import com.librestatic.lightforge.core.designsystem.NavigationPanelCover
import com.librestatic.lightforge.core.designsystem.NavigationPanelRules
import com.librestatic.lightforge.core.designsystem.NavigationPanelScrollBehavior
import com.librestatic.lightforge.core.designsystem.NavigationPanelSpace
import com.librestatic.lightforge.core.designsystem.NavigationPanelState
import com.librestatic.lightforge.core.preferences.NavigationPanelScroll
import com.librestatic.lightforge.core.preferences.NavigationPanelSettings
import com.librestatic.lightforge.core.preferences.NavigationPanelSide
import kotlinx.coroutines.delay

internal fun NavigationPanelSettings.rules() = NavigationPanelRules(
    namesAtStart = namesAtStart,
    namesOnChange = namesOnChange,
    onScroll = when (onScroll) {
        NavigationPanelScroll.Hide -> NavigationPanelScrollBehavior.Hide
        NavigationPanelScroll.Dim -> NavigationPanelScrollBehavior.Dim
        NavigationPanelScroll.Keep -> NavigationPanelScrollBehavior.Keep
    },
    dimWhenIdle = dimWhenIdle,
    idleMillis = idleSeconds * 1_000L,
)

/** Lets the system settle on the stored choices before the names are first shown. */
private const val StartDelayMillis = 300L
private const val DimMillis = 300

/** Room around the panel inside the layer that fades it, so its shadow is not cut. */
private val ShadowRoom = 8.dp

/** Times of the last touch and scroll; plain fields, so a moving finger recomposes nothing. */
private class PanelClock {
    var touched = SystemClock.uptimeMillis()
    var scrolled = 0L
}

/**
 * Draws the floating navigation panel over [content], at the bottom of one edge. [allowed] says
 * whether the screen has it; selections, viewers inside a screen and setup steps take it away
 * through [NavigationPanelCover].
 */
@Composable
internal fun NavigationPanelHost(
    settings: NavigationPanelSettings,
    allowed: Boolean,
    section: RootTab,
    screen: Any,
    createOpen: Boolean,
    onSection: (RootTab) -> Unit,
    onCreate: () -> Unit,
    createMenu: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val rules = settings.rules()
    val onLeft = settings.side == NavigationPanelSide.Left
    val shown = allowed && !NavigationPanelCover.covered && WindowInsets.ime.getBottom(density) == 0
    val assisted = rememberAssistedNavigation()
    var state by remember { mutableStateOf(NavigationPanelState()) }
    var focused by remember { mutableStateOf(false) }
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val inRow = windowHeight < GalleryNavigationPanelDefaults.ShortWindowHeight
    // A row opened to its names covers most of a short window, so it stays folded.
    val roomForNames = !inRow
    // As measured while folded; the usual size until then.
    var width by remember(inRow) {
        mutableStateOf(if (inRow) GalleryNavigationPanelDefaults.RowWidth else GalleryNavigationPanelDefaults.Width)
    }
    var host by remember { mutableStateOf(Rect.Zero) }
    var height by remember(inRow) {
        mutableStateOf(if (inRow) GalleryNavigationPanelDefaults.Width else GalleryNavigationPanelDefaults.Height)
    }
    var namesShown by remember { mutableIntStateOf(0) }
    val clock = remember { PanelClock() }

    var started by rememberSaveable { mutableStateOf(false) }
    var lastSection by rememberSaveable { mutableStateOf(section) }
    LaunchedEffect(shown, section) {
        if (!shown) return@LaunchedEffect
        val names = if (!started) {
            delay(StartDelayMillis)
            started = true
            settings.namesAtStart
        } else {
            lastSection != section && settings.namesOnChange
        }
        lastSection = section
        if (names) {
            state = state.showNames()
            namesShown++
        }
    }
    LaunchedEffect(namesShown) {
        delay(NavigationPanelState.NamesMillis)
        state = state.namesTimedOut()
    }
    LaunchedEffect(screen, shown, NavigationPanelCover.screens) {
        clock.touched = SystemClock.uptimeMillis()
        state = state.screenChanged()
    }
    LaunchedEffect(state.scrolling) {
        if (!state.scrolling) return@LaunchedEffect
        while (true) {
            val left = clock.scrolled + NavigationPanelState.ScrollSettleMillis - SystemClock.uptimeMillis()
            if (left <= 0) break
            delay(left)
        }
        state = state.scrollStopped()
    }
    LaunchedEffect(rules.dimWhenIdle, rules.idleMillis, state.idle) {
        if (state.idle || !rules.dimWhenIdle) return@LaunchedEffect
        while (true) {
            val left = clock.touched + rules.idleMillis - SystemClock.uptimeMillis()
            if (left <= 0) break
            delay(left)
        }
        state = state.idleTimedOut(rules)
    }

    val scroll = remember(rules, density) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f || available.y != 0f) {
                    val now = SystemClock.uptimeMillis()
                    clock.scrolled = now
                    clock.touched = now
                    // A finger moving up (negative) goes towards the end of the list.
                    val next = state.scrolled(rules, -consumed.y / density.density, -available.y / density.density)
                    if (next != state) state = next
                }
                return Offset.Zero
            }
        }
    }

    val safe = WindowInsets.safeDrawing.union(WindowInsets.tappableElement)
    val safeEnd = with(density) {
        (if (onLeft) safe.getLeft(this, direction) else safe.getRight(this, direction)).toDp()
    }
    // Clear of the strip at the edge where a swipe means Back.
    val gesture = with(density) {
        val gestures = WindowInsets.systemGestures
        (if (onLeft) gestures.getLeft(this, direction) else gestures.getRight(this, direction)).toDp()
    }
    val edge = max(safeEnd + GalleryNavigationPanelDefaults.EdgeGap, gesture)
    val bottom = with(density) { safe.getBottom(this).toDp() } + GalleryNavigationPanelDefaults.EdgeGap
    val side: Dp = edge - safeEnd +
        if (inRow) GalleryNavigationPanelDefaults.RowWidth else GalleryNavigationPanelDefaults.Width
    // "Left" is a side of the window, whichever way the language reads.
    val atStart = onLeft == (direction == LayoutDirection.Ltr)
    val space = if (!shown) NavigationPanelSpace() else NavigationPanelSpace(
        bottom = height + GalleryNavigationPanelDefaults.EdgeGap + 8.dp,
        start = if (atStart) side else 0.dp,
        end = if (atStart) 0.dp else side,
        column = !inRow,
        panel = with(density) {
            val left = if (onLeft) host.left + edge.toPx() else host.right - edge.toPx() - width.toPx()
            val top = host.bottom - bottom.toPx() - height.toPx()
            Rect(left, top, left + width.toPx(), top + height.toPx())
        }.takeUnless { host.isEmpty },
    )

    Box(Modifier.fillMaxSize().onGloballyPositioned { host = Rect(it.positionInRoot(), it.size.toSize()) }) {
        Box(
            Modifier.fillMaxSize()
                .nestedScroll(scroll)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        clock.touched = SystemClock.uptimeMillis()
                        val next = state.contentTouched()
                        if (next != state) state = next
                    }
                },
        ) {
            CompositionLocalProvider(LocalNavigationPanelSpace provides space, content = content)
        }
        val appearance = state.appearance(rules, assisted, focused)
        val alpha by animateFloatAsState(
            if (appearance.dimmed && !createOpen) GalleryNavigationPanelDefaults.DimmedAlpha else 1f,
            tween(DimMillis),
            label = "navigationPanelAlpha",
        )
        val towards = if (onLeft) -1 else 1
        AnimatedVisibility(
            visible = shown && (appearance.visible || createOpen),
            enter = slideInHorizontally { towards * it } + fadeIn(),
            exit = slideOutHorizontally { towards * it } + fadeOut(),
            modifier = Modifier
                .align(if (atStart) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(
                    start = if (atStart) edge - ShadowRoom else 0.dp,
                    end = if (atStart) 0.dp else edge - ShadowRoom,
                    bottom = bottom - ShadowRoom,
                ),
        ) {
            ShellNavigationPanel(
                section = section,
                expanded = appearance.expanded && roomForNames,
                inRow = inRow,
                onLeft = onLeft,
                onSection = onSection,
                onCreate = onCreate,
                createMenu = createMenu,
                onShowNames = {
                    clock.touched = SystemClock.uptimeMillis()
                    state = state.showNames()
                    namesShown++
                },
                modifier = Modifier
                    // Faded as one picture: alpha on each part would let the shadow show through.
                    .graphicsLayer { this.alpha = alpha }
                    .padding(ShadowRoom)
                    .onSizeChanged {
                        if (it.height > 0) height = with(density) { it.height.toDp() }
                        if (it.width > 0 && !(appearance.expanded && roomForNames)) width = with(density) { it.width.toDp() }
                    }
                    .onFocusChanged { focused = it.hasFocus }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            clock.touched = SystemClock.uptimeMillis()
                            val next = state.panelTouched()
                            if (next != state) state = next
                        }
                    },
            )
        }
    }
}

/** Photos, Collections and Create, with Search below; [createMenu] opens from Create. */
@Composable
internal fun ShellNavigationPanel(
    section: RootTab,
    expanded: Boolean,
    onLeft: Boolean,
    onSection: (RootTab) -> Unit,
    onCreate: () -> Unit,
    onShowNames: () -> Unit,
    modifier: Modifier = Modifier,
    createMenu: (@Composable () -> Unit)? = null,
    inRow: Boolean = false,
) {
    GalleryNavigationPanel(
        items = listOf(
            GalleryNavItem(
                label = stringResource(R.string.nav_photos),
                icon = GalleryIcons.Image,
                selected = section == RootTab.Photos,
                testTag = "nav-photos",
            ) { onSection(RootTab.Photos) },
            GalleryNavItem(
                label = stringResource(R.string.nav_collections),
                icon = GalleryIcons.Collections,
                selected = section == RootTab.Collections,
                testTag = "nav-collections",
            ) { onSection(RootTab.Collections) },
            GalleryNavItem(
                label = stringResource(R.string.nav_create),
                icon = GalleryIcons.Plus,
                isAction = true,
                testTag = "nav-create",
                anchoredContent = createMenu,
                onClick = onCreate,
            ),
        ),
        search = GalleryNavItem(
            label = stringResource(R.string.nav_search),
            icon = GalleryIcons.Search,
            selected = section == RootTab.Search,
            testTag = "nav-search",
        ) { onSection(RootTab.Search) },
        expanded = expanded,
        onShowNames = onShowNames,
        onLeftSide = onLeft,
        inRow = inRow,
        modifier = modifier,
    )
}

/** Whether a screen reader or switch access is moving through the app. */
@Composable
private fun rememberAssistedNavigation(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    var assisted by remember { mutableStateOf(manager.assistsNavigation()) }
    DisposableEffect(manager) {
        val state = AccessibilityManager.AccessibilityStateChangeListener { assisted = manager.assistsNavigation() }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { assisted = manager.assistsNavigation() }
        manager.addAccessibilityStateChangeListener(state)
        manager.addTouchExplorationStateChangeListener(touch)
        onDispose {
            manager.removeAccessibilityStateChangeListener(state)
            manager.removeTouchExplorationStateChangeListener(touch)
        }
    }
    // Switch access can be turned on while another app is in front without either listener firing.
    LifecycleResumeEffect(manager) {
        assisted = manager.assistsNavigation()
        onPauseOrDispose { }
    }
    return assisted
}

private fun AccessibilityManager.assistsNavigation(): Boolean =
    isTouchExplorationEnabled ||
        getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.id.orEmpty().contains("SwitchAccess", ignoreCase = true) }
