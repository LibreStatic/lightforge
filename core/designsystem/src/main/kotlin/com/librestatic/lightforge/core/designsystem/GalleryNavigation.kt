package com.librestatic.lightforge.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One entry of the root navigation. A destination is a tab that can be [selected]; an [isAction]
 * entry (Create) runs [onClick] and is never shown as selected. [anchoredContent] is composed next
 * to the entry, so a `DropdownMenu` placed there opens anchored to it.
 */
class GalleryNavItem(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    val isAction: Boolean = false,
    val testTag: String? = null,
    val anchoredContent: (@Composable () -> Unit)? = null,
    val onClick: () -> Unit,
)

object GalleryNavigationPanelDefaults {
    val ItemSize = 48.dp
    val IconSize = 24.dp
    val Padding = 4.dp
    val SearchGap = 8.dp
    val Elevation = 6.dp

    /** Gap between the panel and the edges of the window that the system does not use. */
    val EdgeGap = 12.dp

    /** Width with the names folded, and height of the whole column before it is measured. */
    val Width = ItemSize + Padding * 2
    val Height = ItemSize * 3 + Padding * 4 + SearchGap + ItemSize

    const val DimmedAlpha = 0.55f

    /** Under this window height a column would cover the top controls, so the panel lies in a row. */
    val ShortWindowHeight = 480.dp

    /** Width of the row with the names folded. */
    val RowWidth = ItemSize * 3 + Padding * 4 + SearchGap + Width
}

/**
 * The floating navigation: a narrow capsule with the sections and Create, and Search on its own
 * below. Icons only; [expanded] adds the names on the side that faces the content. With [inRow], for
 * short windows, the same parts lie side by side with Search at the outer end.
 */
@Composable
fun GalleryNavigationPanel(
    items: List<GalleryNavItem>,
    search: GalleryNavItem,
    expanded: Boolean,
    onShowNames: () -> Unit,
    modifier: Modifier = Modifier,
    onLeftSide: Boolean = false,
    inRow: Boolean = false,
) {
    val d = GalleryNavigationPanelDefaults
    val container = modifier.testTag("navigation-panel").semantics { isTraversalGroup = true }.selectableGroup()
    if (inRow) {
        val sections: @Composable () -> Unit = {
            PanelSurface {
                Row(Modifier.padding(d.Padding), horizontalArrangement = Arrangement.spacedBy(d.Padding)) {
                    items.forEach { PanelEntry(it, expanded, onLeftSide, onShowNames) }
                }
            }
        }
        val searching: @Composable () -> Unit = {
            PanelSurface {
                Box(Modifier.padding(d.Padding)) { PanelEntry(search, expanded, onLeftSide, onShowNames) }
            }
        }
        Row(container, horizontalArrangement = Arrangement.spacedBy(d.SearchGap)) {
            if (onLeftSide) { searching(); sections() } else { sections(); searching() }
        }
        return
    }
    val edge = if (onLeftSide) Alignment.Start else Alignment.End
    Column(
        container,
        horizontalAlignment = edge,
        verticalArrangement = Arrangement.spacedBy(d.SearchGap),
    ) {
        PanelSurface {
            Column(Modifier.padding(d.Padding), horizontalAlignment = edge, verticalArrangement = Arrangement.spacedBy(d.Padding)) {
                items.forEach { PanelEntry(it, expanded, onLeftSide, onShowNames) }
            }
        }
        PanelSurface {
            Box(Modifier.padding(d.Padding)) { PanelEntry(search, expanded, onLeftSide, onShowNames) }
        }
    }
}

@Composable
private fun PanelSurface(content: @Composable () -> Unit) {
    val d = GalleryNavigationPanelDefaults
    Surface(
        shape = RoundedCornerShape((d.ItemSize + d.Padding * 2) / 2),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shadowElevation = d.Elevation,
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PanelEntry(item: GalleryNavItem, expanded: Boolean, onLeftSide: Boolean, onShowNames: () -> Unit) {
    val d = GalleryNavigationPanelDefaults
    val isSelected = item.selected && !item.isAction
    val container by animateColorAsState(
        if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "navigationPanelIndicator",
    )
    val content = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else LocalContentColor.current
    val tag = item.testTag
    Box {
        Row(
            Modifier
                .heightIn(min = d.ItemSize)
                .clip(RoundedCornerShape(d.ItemSize / 2))
                .background(container)
                .combinedClickable(
                    role = if (item.isAction) Role.Button else Role.Tab,
                    onLongClickLabel = item.label,
                    onLongClick = onShowNames,
                    onClick = item.onClick,
                )
                .semantics {
                    contentDescription = item.label
                    if (!item.isAction) selected = isSelected
                    testTagsAsResourceId = true
                }
                .then(if (tag != null) Modifier.testTag(tag) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides content) {
                if (onLeftSide) PanelIcon(item)
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandHorizontally(expandFrom = if (onLeftSide) Alignment.Start else Alignment.End) + fadeIn(),
                    exit = shrinkHorizontally(shrinkTowards = if (onLeftSide) Alignment.Start else Alignment.End) + fadeOut(),
                ) {
                    Text(
                        item.label,
                        modifier = Modifier.padding(
                            start = if (onLeftSide) 0.dp else 16.dp,
                            end = if (onLeftSide) 16.dp else 0.dp,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!onLeftSide) PanelIcon(item)
            }
        }
        item.anchoredContent?.invoke()
    }
}

@Composable
private fun PanelIcon(item: GalleryNavItem) {
    val d = GalleryNavigationPanelDefaults
    Box(Modifier.size(d.ItemSize), contentAlignment = Alignment.Center) {
        Icon(item.icon, contentDescription = null, modifier = Modifier.size(d.IconSize))
    }
}
