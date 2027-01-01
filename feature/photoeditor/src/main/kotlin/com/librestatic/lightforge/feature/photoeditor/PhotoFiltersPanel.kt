package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.foundation.lazy.rememberLazyListState
import com.librestatic.lightforge.core.designsystem.sidewaysFade
import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.model.EditOperation
import kotlin.math.roundToInt
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider

/** A filter the user made from a reference photo; [id] is a `custom:<uuid>` look id. */
data class PhotoCustomLook(val id: String, val name: String)

/** Built-in looks in carousel order with our own localized names. The ids are fixed by the renderer. */
internal val PhotoBuiltinLooks: List<Pair<String, Int>> = listOf(
    "builtin:vivid" to R.string.photo_editor_filter_vivid,
    "builtin:natural" to R.string.photo_editor_filter_natural,
    "builtin:warm" to R.string.photo_editor_look_warm,
    "builtin:cool" to R.string.photo_editor_look_cool,
    "builtin:golden" to R.string.photo_editor_look_golden,
    "builtin:film" to R.string.photo_editor_look_film,
    "builtin:fade" to R.string.photo_editor_look_fade,
    "builtin:teal_orange" to R.string.photo_editor_look_teal_orange,
    "builtin:pastel" to R.string.photo_editor_look_pastel,
    "builtin:dramatic" to R.string.photo_editor_look_dramatic,
    "builtin:mono" to R.string.photo_editor_filter_mono,
    "builtin:noir" to R.string.photo_editor_look_noir,
)

private val CardWidth = 92.dp

/** Filters tab: Filters / My filters pills, a thumbnail carousel and the intensity slider of the selected look. */
@Composable
internal fun FiltersControls(
    state: PhotoEditorContentState,
    tab: PhotoLooksTab,
    onTabChange: (PhotoLooksTab) -> Unit,
    actions: PhotoPanelActions,
    wrap: Boolean = false,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
        FilterChip(
            selected = tab == PhotoLooksTab.Filters,
            onClick = { onTabChange(PhotoLooksTab.Filters) },
            label = { Text(stringResource(R.string.photo_editor_filters)) },
            modifier = Modifier.testTag("photo-looks-tab-filters"),
        )
        FilterChip(
            selected = tab == PhotoLooksTab.Mine,
            onClick = { onTabChange(PhotoLooksTab.Mine) },
            label = { Text(stringResource(R.string.photo_editor_looks_mine)) },
            modifier = Modifier.testTag("photo-looks-tab-mine"),
        )
    }
    val plain = state.originalPreview ?: state.preview
    fun select(look: EditOperation.Look?) {
        if (look?.id == state.look?.id) return
        actions.onLookPreview(look)
        actions.onLookChangeFinished()
    }
    when (tab) {
        PhotoLooksTab.Filters -> {
            val none: @Composable (Modifier) -> Unit = { cardModifier ->
                LookCard(
                    thumbnail = plain,
                    label = stringResource(R.string.photo_editor_look_none),
                    selected = state.look == null,
                    testTag = "photo-look-none",
                    onClick = { select(null) },
                    modifier = cardModifier,
                )
            }
            val builtin: @Composable (Int, Modifier) -> Unit = { index, cardModifier ->
                val (id, label) = PhotoBuiltinLooks[index]
                LookCard(
                    thumbnail = state.lookThumbnails[id] ?: plain,
                    label = stringResource(label),
                    selected = state.look?.id == id,
                    testTag = "photo-look-$id",
                    onClick = { select(EditOperation.Look(id, 1f)) },
                    modifier = cardModifier,
                )
            }
            if (wrap) {
                PhotoCardGrid(PhotoBuiltinLooks.size + 1, minCellWidth = CardWidth) { index, cardModifier ->
                    if (index == 0) none(cardModifier) else builtin(index - 1, cardModifier)
                }
            } else {
                val rowState = rememberLazyListState()
                LazyRow(Modifier.sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                    item(key = "none") { none(Modifier.width(CardWidth)) }
                    items(PhotoBuiltinLooks.size, key = { PhotoBuiltinLooks[it].first }) {
                        builtin(it, Modifier.width(CardWidth))
                    }
                }
            }
        }
        PhotoLooksTab.Mine -> MyLooks(state, plain, ::select, actions, wrap)
    }
    state.look?.let { look ->
        LookIntensity(
            name = lookName(look.id, state.customLooks),
            intensity = look.intensity,
            onChange = { actions.onLookPreview(EditOperation.Look(look.id, it)) },
            onFinished = actions.onLookChangeFinished,
        )
    }
}

@Composable
private fun lookName(id: String, custom: List<PhotoCustomLook>): String =
    PhotoBuiltinLooks.firstOrNull { it.first == id }?.let { stringResource(it.second) }
        ?: custom.firstOrNull { it.id == id }?.name
        ?: stringResource(R.string.photo_editor_filters)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MyLooks(
    state: PhotoEditorContentState,
    plain: Bitmap?,
    onSelect: (EditOperation.Look?) -> Unit,
    actions: PhotoPanelActions,
    wrap: Boolean,
) {
    var renaming by remember { mutableStateOf<PhotoCustomLook?>(null) }
    var deleting by remember { mutableStateOf<PhotoCustomLook?>(null) }
    val create: @Composable (Modifier) -> Unit = { cardModifier ->
        Surface(
            onClick = actions.onCreateCustomLook,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = cardModifier.testTag("photo-look-create"),
        ) {
            Column(
                Modifier.padding(GallerySpacing.Sm).fillMaxWidth().height(CardWidth + 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs, Alignment.CenterVertically),
            ) {
                Icon(GalleryIcons.Plus, contentDescription = null)
                Text(
                    stringResource(R.string.photo_editor_look_create),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
    val custom: @Composable (PhotoCustomLook, Modifier) -> Unit = { look, cardModifier ->
        var menuOpen by remember { mutableStateOf(false) }
        Box(cardModifier) {
            LookCard(
                thumbnail = state.lookThumbnails[look.id] ?: plain,
                label = look.name,
                selected = state.look?.id == look.id,
                testTag = "photo-look-${look.id}",
                onClick = { onSelect(EditOperation.Look(look.id, 1f)) },
                onLongClick = { menuOpen = true },
                modifier = Modifier.fillMaxWidth(),
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp),
            ) {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.testTag("photo-look-menu-${look.id}"),
                ) {
                    Icon(
                        GalleryIcons.More,
                        contentDescription = stringResource(R.string.photo_editor_look_options, look.name),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            GalleryDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                GalleryMenuItem(
                    text = stringResource(R.string.photo_editor_look_rename),
                    onClick = { menuOpen = false; renaming = look },
                    icon = GalleryIcons.Rename,
                    testTag = "photo-look-rename",
                )
                GalleryMenuDivider()
                GalleryMenuItem(
                    text = stringResource(R.string.photo_editor_look_delete),
                    onClick = { menuOpen = false; deleting = look },
                    icon = GalleryIcons.Trash,
                    destructive = true,
                    testTag = "photo-look-delete",
                )
            }
        }
    }
    if (wrap) {
        PhotoCardGrid(state.customLooks.size + 1, minCellWidth = CardWidth) { index, cardModifier ->
            if (index == 0) {
                create(cardModifier)
            } else {
                val look = state.customLooks[index - 1]
                key(look.id) { custom(look, cardModifier) }
            }
        }
    } else {
        val rowState = rememberLazyListState()
        LazyRow(Modifier.sidewaysFade(rowState), rowState, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
            item(key = "create") { create(Modifier.width(CardWidth)) }
            items(state.customLooks, key = { it.id }) { custom(it, Modifier.width(CardWidth)) }
        }
    }
    renaming?.let { look ->
        RenameLookDialog(
            initial = look.name,
            onDismiss = { renaming = null },
            onConfirm = { actions.onRenameCustomLook(look.id, it); renaming = null },
        )
    }
    deleting?.let { look ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.photo_editor_look_delete_title)) },
            text = { Text(stringResource(R.string.photo_editor_look_delete_body, look.name)) },
            confirmButton = {
                TextButton(
                    onClick = { actions.onDeleteCustomLook(look.id); deleting = null },
                    modifier = Modifier.testTag("photo-look-delete-confirm"),
                ) { Text(stringResource(R.string.photo_editor_look_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.photo_editor_cancel)) }
            },
        )
    }
}

@Composable
private fun RenameLookDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.photo_editor_look_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                label = { Text(stringResource(R.string.photo_editor_look_name)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().testTag("photo-look-name-field"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("photo-look-rename-confirm"),
            ) { Text(stringResource(R.string.photo_editor_look_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.photo_editor_cancel)) }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LookCard(
    thumbnail: Bitmap?,
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .testTag(testTag)
            .semantics { this.selected = selected }
            .combinedClickable(role = Role.RadioButton, onClick = onClick, onLongClick = onLongClick),
    ) {
        Column {
            val image = remember(thumbnail) { thumbnail?.asImageBitmap() }
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant))
            }
            Text(
                label,
                modifier = Modifier.padding(horizontal = GallerySpacing.Sm, vertical = GallerySpacing.Xs).fillMaxWidth(),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                minLines = 2,
            )
        }
    }
}

@Composable
private fun LookIntensity(name: String, intensity: Float, onChange: (Float) -> Unit, onFinished: () -> Unit) {
    val label = stringResource(R.string.photo_editor_look_intensity)
    Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$label · $name", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text("${(intensity * 100).roundToInt()}", style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = intensity * 100f,
            onValueChange = { onChange(it.roundToInt() / 100f) },
            onValueChangeFinished = onFinished,
            valueRange = 0f..100f,
            modifier = Modifier.fillMaxWidth().testTag("photo-look-intensity").semantics { contentDescription = label },
        )
    }
}

/**
 * Lays [count] cards out in as many equal columns as fit [minCellWidth]. A panel too narrow for two
 * columns gets the cards stacked one under the other.
 */
@Composable
internal fun PhotoCardGrid(
    count: Int,
    minCellWidth: Dp,
    modifier: Modifier = Modifier,
    /** For a handful of cards: stack them all rather than leave one alone on a second row. */
    singleRowOrStack: Boolean = false,
    cell: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = GallerySpacing.Sm
        val fitting = ((maxWidth + gap) / (minCellWidth + gap)).toInt().coerceIn(1, count.coerceAtLeast(1))
        val columns = if (singleRowOrStack && fitting < count) 1 else fitting
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (start in 0 until count step columns) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (index in start until start + columns) {
                        if (index < count) cell(index, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
