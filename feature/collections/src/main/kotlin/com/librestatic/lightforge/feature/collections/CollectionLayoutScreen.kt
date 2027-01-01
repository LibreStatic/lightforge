package com.librestatic.lightforge.feature.collections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion

private val TwoListsWidth = 600.dp

/**
 * Order and visibility of the shortcuts and sections of Collections. Each change is saved as it is
 * made through [onSave]; entries that are not [available] now stay listed and keep their place.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CollectionLayoutScreen(
    order: List<String>,
    hidden: Set<String>,
    labels: Map<String, String>,
    available: Set<String>,
    failed: Boolean,
    onSave: (List<String>, Set<String>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    // The screen keeps its own copy: what was saved arrives later and must not move a row under the finger.
    var layout by remember { mutableStateOf(collectionLayoutOf(order, hidden)) }
    var savedLayout by remember { mutableStateOf(layout) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    fun save() {
        savedLayout = layout
        onSave(layout.savedOrder(order), layout.savedHidden(hidden))
    }
    fun change(next: CollectionLayout) {
        if (next == layout) return
        layout = next
        save()
    }
    BoxWithConstraints(modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag("collection-layout-screen")) {
        val twoLists = maxWidth >= TwoListsWidth
        // The same width the home gives its shortcuts.
        val shortcutWidth = minOf(maxWidth, 1_200.dp) - GallerySpacing.Lg * 2
        val onHome = collectionShortcutLimit(collectionShortcutColumns(shortcutWidth, LocalDensity.current.fontScale))
        val dragHint = stringResource(R.string.collection_layout_hint_drag)
        val shownHint = stringResource(R.string.collection_layout_hint_shown, onHome)
        val shortcuts: @Composable (Modifier, Boolean) -> Unit = { listModifier, titled ->
            LayoutList(
                "shortcuts", layout.shortcuts, layout.hidden, labels, available, "$dragHint $shownHint",
                stringResource(R.string.collections_shortcuts).takeIf { titled },
                onMove = { id, target -> layout = layout.moved(id, target) }, onDrop = { if (layout != savedLayout) save() },
                onStep = { id, target -> change(layout.moved(id, target)) }, onToggle = { change(layout.toggled(it)) }, modifier = listModifier,
            )
        }
        val sections: @Composable (Modifier, Boolean) -> Unit = { listModifier, titled ->
            LayoutList(
                "sections", layout.sections, layout.hidden, labels, available, dragHint,
                stringResource(R.string.collection_layout_sections).takeIf { titled },
                onMove = { id, target -> layout = layout.moved(id, target) }, onDrop = { if (layout != savedLayout) save() },
                onStep = { id, target -> change(layout.moved(id, target)) }, onToggle = { change(layout.toggled(it)) }, modifier = listModifier,
            )
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            GalleryTopAppBar(
                title = stringResource(R.string.collection_layout_manage),
                onBack = onBack,
                navigationContentDescription = stringResource(R.string.people_back),
                actions = {
                    LayoutMenu(
                        canShowAll = layout.hidden.isNotEmpty(),
                        onShowAll = { change(layout.copy(hidden = emptySet())) },
                        onReset = { confirmReset = true },
                    )
                },
                // The shell already applied the top inset.
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
            if (failed) Row(
                Modifier.fillMaxWidth().padding(horizontal = GallerySpacing.Lg).testTag("collection-layout-error"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.collection_layout_failed), Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = ::save) { Text(stringResource(R.string.smart_retry)) }
            }
            if (twoLists) Row(
                Modifier.widthIn(max = 1_200.dp).fillMaxSize().padding(horizontal = GallerySpacing.Lg),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                shortcuts(Modifier.weight(1f), true)
                sections(Modifier.weight(1f), true)
            } else {
                PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                    listOf(R.string.collections_shortcuts to "shortcuts", R.string.collection_layout_sections to "sections").forEachIndexed { index, (title, tag) ->
                        Tab(
                            selected = tab == index,
                            onClick = { tab = index },
                            text = { Text(stringResource(title)) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("collection-layout-tab-$tag"),
                        )
                    }
                }
                Box(Modifier.fillMaxSize().padding(horizontal = GallerySpacing.Lg)) {
                    if (tab == 0) shortcuts(Modifier, false) else sections(Modifier, false)
                }
            }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(stringResource(R.string.collection_layout_reset_title)) },
        text = { Text(stringResource(R.string.collection_layout_reset_body)) },
        confirmButton = {
            TextButton(
                onClick = {
                    confirmReset = false
                    layout = collectionLayoutOf(emptyList(), emptySet())
                    savedLayout = layout
                    onSave(emptyList(), emptySet())
                },
                modifier = Modifier.testTag("collection-layout-reset-confirm"),
            ) { Text(stringResource(R.string.collection_layout_reset)) }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.moment_cancel)) } },
    )
}

@Composable
private fun LayoutMenu(canShowAll: Boolean, onShowAll: () -> Unit, onReset: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("collection-layout-more")) {
        Icon(GalleryIcons.More, contentDescription = stringResource(R.string.collection_layout_options))
    }
    GalleryDropdownMenu(expanded, { expanded = false }) {
        GalleryMenuItem(stringResource(R.string.collection_layout_show_all), { expanded = false; onShowAll() },
            icon = GalleryIcons.Visibility, enabled = canShowAll, testTag = "collection-layout-show-all")
        GalleryMenuItem(stringResource(R.string.collection_layout_reset), { expanded = false; onReset() },
            icon = GalleryIcons.Undo, testTag = "collection-layout-reset")
    }
}

@Composable
private fun LayoutList(
    name: String,
    ids: List<String>,
    hidden: Set<String>,
    labels: Map<String, String>,
    available: Set<String>,
    hint: String,
    title: String?,
    onMove: (id: String, target: String) -> Unit,
    onDrop: () -> Unit,
    /** One place up or down from a screen reader. */
    onStep: (id: String, target: String) -> Unit,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    val reorder = rememberCollectionReorderState(list, movable = { it in ids }, onMove = onMove, onDrop = onDrop)
    val still = rememberGalleryReducedMotion()
    LazyColumn(
        modifier.widthIn(max = 720.dp).fillMaxSize().testTag("collection-layout-list-$name").collectionReorder(reorder),
        state = list,
        contentPadding = PaddingValues(bottom = galleryBottomContentPadding(GallerySpacing.Lg)),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "layout-hint") {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (title != null) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        itemsIndexed(ids, key = { _, id -> id }) { index, id ->
            val lifted = reorder.isLifted(id)
            LayoutRow(
                id = id, label = labels.getValue(id), visible = id !in hidden, available = id in available, lifted = lifted,
                shape = if (lifted) MaterialTheme.shapes.large else groupedRowShape(index, ids.size),
                onToggle = { onToggle(id) },
                onUp = ids.getOrNull(index - 1)?.let { target -> { onStep(id, target) } },
                onDown = ids.getOrNull(index + 1)?.let { target -> { onStep(id, target) } },
                modifier = (if (lifted || still) Modifier else Modifier.animateItem())
                    .zIndex(if (lifted) 1f else 0f)
                    .graphicsLayer { translationY = reorder.translation(id) },
            )
        }
    }
}

@Composable
private fun LayoutRow(
    id: String,
    label: String,
    visible: Boolean,
    available: Boolean,
    lifted: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    onToggle: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val up = stringResource(R.string.collection_layout_move_up_label, label)
    val down = stringResource(R.string.collection_layout_move_down_label, label)
    val show = stringResource(R.string.collection_layout_show_label, label)
    val shadow: Dp = if (lifted) 8.dp else 0.dp
    Surface(
        color = if (lifted) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (lifted) colors.onSecondaryContainer else colors.onSurface,
        shape = shape,
        shadowElevation = shadow,
        modifier = modifier.fillMaxWidth().testTag("collection-layout-$id").semantics(mergeDescendants = true) {
            customActions = listOfNotNull(
                onUp?.let { CustomAccessibilityAction(up) { it(); true } },
                onDown?.let { CustomAccessibilityAction(down) { it(); true } },
            )
        },
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            // Hidden entries step back; the crossed eye says why.
            val content = if (lifted) colors.onSecondaryContainer else if (visible) colors.onSurface else colors.onSurfaceVariant
            Icon(collectionLayoutIcon(id), contentDescription = null, tint = content)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = content)
                if (!available) Text(stringResource(R.string.collection_layout_unavailable), style = MaterialTheme.typography.bodySmall, color = content)
            }
            IconToggleButton(
                checked = visible,
                onCheckedChange = { onToggle() },
                modifier = Modifier.testTag("collection-layout-toggle-$id").semantics { contentDescription = show },
            ) {
                Icon(if (visible) GalleryIcons.Visibility else GalleryIcons.VisibilityOff, contentDescription = null, tint = content)
            }
            Box(Modifier.width(CollectionDragHandleWidth).heightIn(min = 48.dp).testTag("collection-layout-handle-$id"), contentAlignment = Alignment.Center) {
                Icon(GalleryIcons.DragHandle, contentDescription = null, tint = if (lifted) colors.onSecondaryContainer else colors.onSurfaceVariant)
            }
        }
    }
}
