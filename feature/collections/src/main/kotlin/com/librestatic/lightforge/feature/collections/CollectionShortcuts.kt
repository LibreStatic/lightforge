package com.librestatic.lightforge.feature.collections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.clearOfNavigationPanel
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding

/** Shortcuts per row: two on a phone, up to four when there is room, one when the text is very large. */
internal fun collectionShortcutColumns(width: Dp, fontScale: Float): Int {
    val columns = (width / 150.dp).toInt().coerceIn(2, 4)
    return if (width / columns < 120.dp * fontScale) (columns - 1).coerceAtLeast(1) else columns
}

/** How many shortcuts the home has room for before "See all": three rows on a phone, two when more fit in each. */
internal fun collectionShortcutLimit(columns: Int): Int = maxOf(6, columns * 2)

/** The first shortcuts in an even grid, without the [hidden] ones; "See all" lists [all] of them. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CollectionShortcutsSection(all: List<CollectionCardSpec>, hidden: Set<String>, onSeeAll: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(bottom = CollectionTileGap)
            .semantics { testTagsAsResourceId = true }.testTag("collections-shortcuts"),
    ) {
        val columns = collectionShortcutColumns(maxWidth, fontScale)
        val first = homeShortcuts(all, collectionShortcutLimit(columns)) { it.key in hidden }
        Column(verticalArrangement = Arrangement.spacedBy(CollectionTileGap)) {
            Row(Modifier.fillMaxWidth().clearOfNavigationPanel().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.collections_shortcuts),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (all.size > first.size) TextButton(onClick = onSeeAll, modifier = Modifier.testTag("collections-shortcuts-all")) {
                    Text(stringResource(R.string.collections_shortcuts_see_all, all.size), maxLines = 1)
                }
            }
            first.chunked(columns).forEach { row ->
                // Tiles in a row share the height of the one whose name needs two lines.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(CollectionTileGap)) {
                    row.forEach { ShortcutTile(it, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun CollectionIconBadge(icon: ImageVector) {
    Box(
        Modifier.size(32.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.shortcutSemantics(card: CollectionCardSpec): Modifier =
    semantics { contentDescription = "${card.title}. ${card.body}" }
        .then(card.tag?.let { Modifier.semantics { testTagsAsResourceId = true }.testTag(it) } ?: Modifier)

@Composable
private fun ShortcutTile(card: CollectionCardSpec, modifier: Modifier) {
    Surface(
        onClick = card.onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.heightIn(min = 56.dp).shortcutSemantics(card),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            card.icon?.let { CollectionIconBadge(it) }
            Text(card.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Rows of one group: large corners at its ends, small ones between rows. */
internal fun groupedRowShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 20.dp else 4.dp
    val bottom = if (index == count - 1) 20.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** The button that opens the order and visibility screen, in the title of Collections and of the full list. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ManageCollectionsButton(tag: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag(tag)) {
        Icon(GalleryIcons.Tune, contentDescription = stringResource(R.string.collection_layout_manage))
    }
}

/** Every shortcut, hidden ones too, so none becomes unreachable. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AllShortcutsContent(shortcuts: List<CollectionCardSpec>, onBack: () -> Unit, onManage: (() -> Unit)?) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        GalleryTopAppBar(
            title = stringResource(R.string.collections_shortcuts_all),
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.people_back),
            actions = { if (onManage != null) ManageCollectionsButton("collections-shortcuts-manage", onManage) },
            // The shell already applied the top inset.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        LazyColumn(
            Modifier.fillMaxSize().widthIn(max = 720.dp).semantics { testTagsAsResourceId = true }.testTag("collections-shortcuts-list"),
            contentPadding = PaddingValues(
                start = GallerySpacing.Lg, end = GallerySpacing.Lg, top = 8.dp, bottom = galleryBottomContentPadding(GallerySpacing.Lg),
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(shortcuts, key = { _, card -> card.key }) { index, card ->
                Surface(
                    onClick = card.onClick,
                    shape = groupedRowShape(index, shortcuts.size),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().shortcutSemantics(card),
                ) {
                    Row(
                        Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        card.icon?.let { CollectionIconBadge(it) }
                        Text(card.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}
