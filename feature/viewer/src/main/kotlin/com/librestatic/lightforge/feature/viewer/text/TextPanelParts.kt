package com.librestatic.lightforge.feature.viewer.text

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.feature.viewer.R

// Motion: short and without bounce. The theme's expressive springs overshoot, which reads as playful where this
// panel wants to feel calm, so plain eased tweens are used; everything snaps when the person asked for less motion.

internal val LocalReducedMotion = compositionLocalOf { false }

private const val SpatialMillis = 300
private const val EffectsMillis = 180

@Composable
internal fun <T> spatialSpec(): FiniteAnimationSpec<T> =
    if (LocalReducedMotion.current) snap() else tween(SpatialMillis, easing = FastOutSlowInEasing)

@Composable
internal fun <T> exitSpec(): FiniteAnimationSpec<T> =
    if (LocalReducedMotion.current) snap() else tween(SpatialMillis - 80, easing = FastOutSlowInEasing)

@Composable
internal fun <T> effectsSpec(): FiniteAnimationSpec<T> =
    if (LocalReducedMotion.current) snap() else tween(EffectsMillis)

/** Swapping one strip for another: the old one fades up and out, the new one fades up into place, and the height eases. */
@Composable
private fun swapTransition(): ContentTransform {
    val fade = effectsSpec<Float>()
    val slide = spatialSpec<IntOffset>()
    val size = spatialSpec<IntSize>()
    return ContentTransform(
        targetContentEnter = fadeIn(fade) + slideInVertically(slide) { it / 5 },
        initialContentExit = fadeOut(fade) + slideOutVertically(slide) { -it / 5 },
        targetContentZIndex = 0f,
        sizeTransform = SizeTransform(clip = false) { _, _ -> size },
    )
}

/** A block of the panel that eases in and out of the column, with the gap above it inside so a hidden one leaves no gap. */
@Composable
internal fun ColumnScope.Reveal(visible: Boolean, modifier: Modifier = Modifier, fill: Boolean = false, content: @Composable () -> Unit) {
    val fade = effectsSpec<Float>()
    val size = spatialSpec<IntSize>()
    AnimatedVisibility(
        visible,
        modifier,
        enter = fadeIn(fade) + expandVertically(size),
        exit = fadeOut(fade) + shrinkVertically(size),
    ) {
        Box(Modifier.then(if (fill) Modifier.fillMaxSize() else Modifier).padding(top = 12.dp)) { content() }
    }
}

/** What the strip under the title shows: the pick, the values worth copying, or a hint. */
internal enum class Strip { Selection, Values, Hint }

internal fun stripFor(hasSelection: Boolean, values: List<DetectedValue>): Strip = when {
    hasSelection -> Strip.Selection
    values.isNotEmpty() -> Strip.Values
    else -> Strip.Hint
}

/** Compact strip: values, the pick count or a hint, one replacing the other with a soft slide. */
@Composable
internal fun StripContent(strip: Strip, values: List<DetectedValue>, state: PanelState, actions: PanelActions) {
    val transition = swapTransition()
    AnimatedContent(strip, transitionSpec = { transition }, label = "textStrip") { target ->
        when (target) {
            Strip.Selection -> SelectionBar(state)
            Strip.Values -> ValuesStrip(values, state, actions, scrolling = true)
            Strip.Hint -> Text(
                stringResource(R.string.viewer_detected_text_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(min = 40.dp).padding(vertical = 10.dp),
            )
        }
    }
}

/** The values with a plain label saying what a tap does. In a narrow panel they scroll sideways, otherwise they wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ValuesStrip(values: List<DetectedValue>, state: PanelState, actions: PanelActions, scrolling: Boolean) {
    Column(Modifier.fillMaxWidth().testTag("viewerTextValues"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.viewer_detected_text_values_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (scrolling) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEachIndexed { index, value -> ValueChip(value, index, state, actions) }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEachIndexed { index, value -> ValueChip(value, index, state, actions) }
            }
        }
    }
}

private fun DetectedValueKind.icon(): ImageVector = when (this) {
    DetectedValueKind.Money -> Icons.Outlined.Payments
    DetectedValueKind.DateTime -> Icons.Outlined.Event
    DetectedValueKind.Digits -> Icons.Outlined.Tag
    DetectedValueKind.Email -> Icons.Outlined.Mail
    DetectedValueKind.Url -> Icons.Outlined.Link
    DetectedValueKind.Phone -> Icons.Outlined.Phone
}

private fun DetectedValueKind.descriptionRes(): Int = when (this) {
    DetectedValueKind.Money -> R.string.viewer_detected_text_copy_amount
    DetectedValueKind.DateTime -> R.string.viewer_detected_text_copy_date
    DetectedValueKind.Digits -> R.string.viewer_detected_text_copy_value
    DetectedValueKind.Email -> R.string.viewer_detected_text_copy_email
    DetectedValueKind.Url -> R.string.viewer_detected_text_copy_link
    DetectedValueKind.Phone -> R.string.viewer_detected_text_copy_phone
}

/** A value with an icon for its kind. Tapping copies it whole, and the chip says "Copied" for a moment. */
@Composable
private fun ValueChip(value: DetectedValue, index: Int, state: PanelState, actions: PanelActions) {
    val copied = state.copiedValue == value.text
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (copied) colors.primaryContainer else colors.secondaryContainer, effectsSpec(), label = "chipContainer")
    val content by animateColorAsState(if (copied) colors.onPrimaryContainer else colors.onSecondaryContainer, effectsSpec(), label = "chipContent")
    val description = stringResource(value.kind.descriptionRes(), value.text)
    val fade = effectsSpec<Float>()
    val size = spatialSpec<IntSize>()
    Surface(
        onClick = { actions.copyValue(value.text) },
        shape = RoundedCornerShape(12.dp),
        color = container,
        contentColor = content,
        modifier = Modifier.semantics { contentDescription = description }.testTag("viewerTextValue-$index"),
    ) {
        AnimatedContent(
            copied,
            transitionSpec = { ContentTransform(fadeIn(fade), fadeOut(fade), sizeTransform = SizeTransform(clip = true) { _, _ -> size }) },
            label = "chipFeedback",
        ) { done ->
            Row(
                Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(if (done) Icons.Outlined.Check else value.kind.icon(), contentDescription = null, Modifier.size(18.dp))
                Text(
                    if (done) stringResource(R.string.viewer_detected_text_value_copied) else value.display,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun SelectionBar(state: PanelState) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().testTag("viewerTextSelection"),
    ) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.viewer_detected_text_selected_count, state.shownCount, state.shownCount),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton({ state.set(emptySet()) }, Modifier.testTag("viewerTextClear")) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.viewer_detected_text_clear_selection))
            }
        }
    }
}

/** The blocks as text, one row each; tapping a row picks it like tapping it on the photo. */
@Composable
internal fun ReadingList(blocks: List<TextBlock>, state: PanelState, modifier: Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth().testTag("viewerTextReading"),
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier.verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            blocks.forEach { block -> ReadingRow(block, block.id in state.selected) { state.toggle(block.id) } }
        }
    }
}

@Composable
private fun ReadingRow(block: TextBlock, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (selected) colors.secondaryContainer else colors.surfaceContainerLowest, effectsSpec(), label = "rowContainer")
    val content by animateColorAsState(if (selected) colors.onSecondaryContainer else colors.onSurface, effectsSpec(), label = "rowContent")
    val fade = effectsSpec<Float>()
    val size = spatialSpec<IntSize>()
    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = container,
        contentColor = content,
        modifier = Modifier.fillMaxWidth().testTag("viewerTextRow-${block.id}"),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(block.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            AnimatedVisibility(selected, enter = fadeIn(fade) + expandHorizontally(size), exit = fadeOut(fade) + shrinkHorizontally(size)) {
                Icon(Icons.Outlined.Check, contentDescription = null, Modifier.padding(start = 8.dp).size(20.dp))
            }
        }
    }
}

/** The outline of one block on the photo; the tint, the border and the check badge ease when it is picked. */
@Composable
internal fun BlockOverlay(block: TextBlock, selected: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    // A light tint of primary keeps the photo's own text readable under a selected block; an opaque
    // container colour would wash it out.
    val tint by animateFloatAsState(if (selected) 0.22f else 0.06f, effectsSpec(), label = "blockTint")
    val stroke by animateDpAsState(if (selected) 2.dp else 1.5.dp, effectsSpec(), label = "blockStroke")
    val fade = effectsSpec<Float>()
    BoxWithConstraints(modifier) {
        // The badge shrinks with the block, so on a small block (a table cell) it never covers the text it marks.
        val badge = (minOf(maxWidth, maxHeight) * 0.6f).coerceIn(10.dp, 22.dp)
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(colors.primary.copy(alpha = tint), shape)
                .border(BorderStroke(stroke, colors.primary), shape)
                .semantics(mergeDescendants = true) { contentDescription = block.text }
                .toggleable(selected, role = Role.Checkbox, onValueChange = { onToggle() })
                .testTag("viewerTextBlock-${block.id}"),
        )
        // The badge sits on the block's top-right corner; it is decoration, the checkbox state already says "selected".
        AnimatedVisibility(
            selected,
            Modifier.align(Alignment.TopEnd).offset(x = badge * 0.36f, y = -badge * 0.36f).testTag("viewerTextBadge-${block.id}"),
            enter = fadeIn(fade) + scaleIn(effectsSpec(), initialScale = 0.5f),
            exit = fadeOut(fade) + scaleOut(effectsSpec(), targetScale = 0.5f),
        ) {
            Box(Modifier.size(badge).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(badge * 0.68f))
            }
        }
    }
}

@Composable
internal fun CopiedNotice(visible: Boolean) {
    val fade = effectsSpec<Float>()
    val slide = spatialSpec<IntOffset>()
    val size = spatialSpec<IntSize>()
    AnimatedVisibility(
        visible,
        enter = fadeIn(fade) + slideInVertically(slide) { it / 2 } + expandVertically(size),
        exit = fadeOut(fade) + slideOutVertically(slide) { it / 2 } + shrinkVertically(size),
    ) {
        Box(Modifier.padding(top = 12.dp)) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("viewerTextCopied"),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Check, contentDescription = null, Modifier.size(20.dp))
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.viewer_detected_text_copied), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** Whether Copy keeps room for its label next to [iconCount] icon buttons in [width]. */
internal fun actionsFitOneRow(width: Dp, iconCount: Int): Boolean = width >= (48.dp + 8.dp) * iconCount + 112.dp

/** A filled Copy, then Share, Search and More as icons: on one row, or under Copy in a panel too narrow for both. */
@Composable
internal fun ActionBar(actions: PanelActions, modifier: Modifier = Modifier) {
    // The cap goes first: a caller's fillMaxWidth then fills the capped width, so Copy stays a sensible size on wide panels.
    BoxWithConstraints(Modifier.widthIn(max = 480.dp).then(modifier).testTag("viewerTextActions")) {
        val copy: @Composable (Modifier) -> Unit = { copyModifier ->
            Button(actions.copy, copyModifier.heightIn(min = 48.dp).testTag("viewerTextCopy"), contentPadding = PaddingValues(horizontal = 16.dp)) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.viewer_detected_text_copy), maxLines = 1)
            }
        }
        if (actionsFitOneRow(maxWidth, if (actions.search != null) 3 else 2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                copy(Modifier.weight(1f))
                SecondaryActions(actions)
            }
        } else {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                copy(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SecondaryActions(actions) }
            }
        }
    }
}

@Composable
private fun SecondaryActions(actions: PanelActions) {
    var menuOpen by remember { mutableStateOf(false) }
    FilledTonalIconButton(actions.share, Modifier.testTag("viewerTextShare")) {
        Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.viewer_detected_text_share))
    }
    actions.search?.let { search ->
        FilledTonalIconButton(search, Modifier.testTag("viewerTextSearch")) {
            Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.viewer_detected_text_search))
        }
    }
    Box {
        FilledTonalIconButton({ menuOpen = true }, Modifier.testTag("viewerTextMore")) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.viewer_detected_text_more))
        }
        DropdownMenu(menuOpen, { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.viewer_detected_text_select_all)) },
                onClick = { menuOpen = false; actions.selectAll() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.viewer_detected_text_copy_one_line)) },
                onClick = { menuOpen = false; actions.copyOneLine() },
            )
        }
    }
}
