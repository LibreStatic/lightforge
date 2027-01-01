package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryGridMetrics
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.galleryGridItemAnimation
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import kotlinx.coroutines.CancellationException

private val CoverShape = RoundedCornerShape(28.dp)
internal const val ManualMomentTilePixels = 384
private const val CoverPixels = 1080

/** The photos of the draft and what the person can do with them; positions are the visible ones. */
internal class ManualMomentPhotos(
    val shown: List<String>,
    val byId: Map<String, TimelineMedia>,
    val enabled: Boolean,
    val loadImage: ManualMomentImageLoader,
    val cover: String?,
    val onMove: (from: Int, to: Int) -> Unit,
    val onRemove: (id: String) -> Unit,
    val onCover: (id: String) -> Unit,
    /** Opens the library to add photos; null where photos cannot be added. */
    val onAdd: (() -> Unit)? = null,
)

/** The cover photo, labelled as such; [onChange] is null when there is nothing else to choose. */
@Composable
internal fun ManualMomentCover(
    media: TimelineMedia?,
    enabled: Boolean,
    loadImage: ManualMomentImageLoader,
    onChange: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clip(CoverShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Crossfade(media, label = "cover") { ManualMomentImage(it, CoverPixels, loadImage, Modifier.fillMaxSize()) }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp).heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (media != null) ManualMomentCoverLabel(GalleryOverlayTokens.ControlSurface, GalleryOverlayTokens.Content,
                Modifier.weight(1f, fill = false).padding(end = 8.dp))
            if (onChange != null) FilledTonalButton(onClick = onChange, enabled = enabled,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                modifier = Modifier.testTag("manual-moment-cover-change")) {
                Text(stringResource(R.string.manual_moment_cover_change), maxLines = 1)
            }
        }
    }
}

/** The title, always editable in place. [hint] is what the memory is called while it is empty. */
@Composable
internal fun ManualMomentTitle(
    title: String,
    onTitleChange: (String) -> Unit,
    enabled: Boolean,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = title, onValueChange = onTitleChange, enabled = enabled, singleLine = true,
        label = { Text(stringResource(R.string.manual_moment_title_label)) },
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Only shows that the title can be changed; the field itself is the control.
        trailingIcon = { Icon(GalleryIcons.Edit, contentDescription = null) },
        textStyle = MaterialTheme.typography.titleMedium,
        shape = GalleryShapes.Card,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = modifier.testTag("manual-moment-title"),
    )
}

/** The same words on the big photo and on its place in the grid, so they read as the same photo. */
@Composable
internal fun ManualMomentCoverLabel(color: Color, contentColor: Color, modifier: Modifier = Modifier) {
    val text = stringResource(R.string.manual_moment_cover)
    val style = MaterialTheme.typography.labelMedium
    val textWidth = rememberTextMeasurer().measure(text, style, maxLines = 1).size.width
    BoxWithConstraints(modifier) {
        // On small photos or with large text only the word fits, or else only the icon: never a cut word.
        val wordWidth = with(LocalDensity.current) { textWidth.toDp() } + 17.dp
        val word = wordWidth <= maxWidth
        val icon = !word || wordWidth + 19.dp <= maxWidth
        Surface(shape = CircleShape, color = color, contentColor = contentColor) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (icon) Icon(GalleryIcons.Image, contentDescription = if (word) null else text, Modifier.size(if (word) 14.dp else 18.dp))
                if (word) Text(text, style = style, maxLines = 1)
            }
        }
    }
}

/** Whether screenshots and documents enter this memory, plus what a memory can hold. */
@Composable
internal fun ManualMomentOptions(
    includeSpecial: Boolean,
    onIncludeSpecialChange: (Boolean) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    /** How many photos of the draft are not listed because the switch is off. */
    leftOut: Int = 0,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = GalleryShapes.Card,
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(includeSpecial, enabled = enabled, role = Role.Switch, onValueChange = onIncludeSpecialChange)
                    .testTag("manual-moment-include-special").heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.manual_moment_include_special), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (leftOut > 0) pluralStringResource(R.plurals.manual_moment_left_out, leftOut, leftOut)
                        else stringResource(R.string.manual_moment_include_special_body),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = includeSpecial, onCheckedChange = null, enabled = enabled)
            }
        }
        Text(stringResource(R.string.manual_moment_explanation), Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The one primary action, with what went wrong right above it so it is seen from any scroll. */
@Composable
internal fun ManualMomentSave(
    working: Boolean,
    enabled: Boolean,
    message: String?,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.manual_moment_save),
    /** Something to know that is not a problem to solve; an error goes first. */
    notice: String? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val colors = MaterialTheme.colorScheme
        val shown = message ?: notice
        if (shown != null) Surface(color = if (message != null) colors.errorContainer else colors.surfaceContainerHighest,
            contentColor = if (message != null) colors.onErrorContainer else colors.onSurface, shape = GalleryShapes.Plate) {
            Text(shown, Modifier.fillMaxWidth().padding(12.dp).testTag(if (message != null) "manual-moment-error" else "manual-moment-notice")
                .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
        }
        GalleryProgressSlot(working) { GalleryIndeterminateProgressIndicator(Modifier.testTag("manual-moment-progress")) }
        Button(onClick = onSave, enabled = enabled,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).testTag("manual-moment-save")) {
            Text(if (working) stringResource(R.string.manual_moment_working) else label,
                style = MaterialTheme.typography.titleSmall)
        }
    }
}

/**
 * The photos in their order. Long press and drag reorders them; a tap opens the same moves as a
 * menu, and screen readers get them as actions. [header] goes above, in the same scroll.
 */
@Composable
internal fun ManualMomentPhotoGrid(
    photos: ManualMomentPhotos,
    state: LazyGridState,
    minTile: Dp,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    header: LazyGridScope.() -> Unit = {},
) {
    val shown = photos.shown
    val reorder = rememberManualMomentReorderState(state, movable = { it is String && it in photos.byId }) { id, target ->
        photos.onMove(shown.indexOf(id), shown.indexOf(target))
    }
    // The photo moved from the menu announces its new place.
    var announced by remember { mutableStateOf<String?>(null) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minTile),
        state = state,
        modifier = modifier.testTag("manual-moment-list").manualMomentReorder(reorder, photos.enabled && shown.size > 1),
        contentPadding = PaddingValues(bottom = bottomPadding),
        // The look of Photos. The tiles stay a little larger than there, because each one has its own controls.
        horizontalArrangement = Arrangement.spacedBy(GalleryGridMetrics.Gap),
        verticalArrangement = Arrangement.spacedBy(GalleryGridMetrics.Gap),
        userScrollEnabled = reorder.draggedId == null,
    ) {
        header()
        item("photos-header", span = { GridItemSpan(maxLineSpan) }) { ManualMomentPhotosHeader(photos) }
        itemsIndexed(shown, key = { _, id -> id }) { index, id ->
            ManualMomentTile(photos, reorder, id, index, announce = announced == id) { target ->
                announced = id
                photos.onMove(index, target)
            }
        }
    }
}

/** How many photos there are and how to order them, or the request to choose the cover. */
@Composable
private fun ManualMomentPhotosHeader(photos: ManualMomentPhotos) {
    val count = photos.shown.size
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(pluralStringResource(R.plurals.manual_moment_count, count, count),
                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (photos.onAdd != null) FilledTonalButton(onClick = photos.onAdd, enabled = photos.enabled,
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                modifier = Modifier.testTag("manual-moment-add")) {
                Icon(GalleryIcons.Plus, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.memories_add), maxLines = 1)
            }
        }
        if (count > 1) Text(stringResource(R.string.manual_moment_order_hint),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LazyGridItemScope.ManualMomentTile(
    photos: ManualMomentPhotos,
    reorder: ManualMomentReorderState,
    id: String,
    index: Int,
    announce: Boolean,
    onMoveTo: (Int) -> Unit,
) {
    val count = photos.shown.size
    val media = photos.byId[id]
    var menu by remember { mutableStateOf(false) }
    val lifted = reorder.isLifted(id)
    val canMove = photos.enabled && count > 1
    val isCover = id == photos.cover
    val position = stringResource(R.string.manual_moment_photo, index + 1, count)
    val place = if (isCover) stringResource(R.string.manual_moment_cover_current, position) else position
    val description = if (media != null && media.kind == MediaKind.Image && !media.isTrashed) place
    else "$place, ${stringResource(R.string.manual_moment_unavailable)}"
    val before = stringResource(R.string.manual_moment_up)
    val after = stringResource(R.string.manual_moment_down)
    val remove = stringResource(R.string.manual_moment_remove)
    val useAsCover = stringResource(R.string.manual_moment_cover_use)
    Box(
        // A lifted tile follows the finger; the others glide to make room for it.
        (if (lifted) Modifier.zIndex(1f) else galleryGridItemAnimation())
            .graphicsLayer {
                val shift = reorder.translation(id)
                translationX = shift.x
                translationY = shift.y
                val scale = if (reorder.draggedId == id) 1.06f else 1f
                scaleX = scale
                scaleY = scale
                shadowElevation = if (reorder.draggedId == id) 8.dp.toPx() else 0f
                shape = GalleryShapes.Thumbnail
                clip = true
            }
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .testTag("manual-moment-source-$id")
            .clickable(enabled = canMove, role = Role.Button) {
                if (reorder.draggedId == null) menu = true
            }
            .semantics {
                contentDescription = description
                if (announce) liveRegion = LiveRegionMode.Polite
                if (canMove) customActions = buildList {
                    if (!isCover) add(CustomAccessibilityAction(useAsCover) { photos.onCover(id); true })
                    if (index > 0) add(CustomAccessibilityAction(before) { onMoveTo(index - 1); true })
                    if (index < count - 1) add(CustomAccessibilityAction(after) { onMoveTo(index + 1); true })
                    add(CustomAccessibilityAction(remove) { photos.onRemove(id); true })
                }
            },
    ) {
        ManualMomentImage(media, ManualMomentTilePixels, photos.loadImage, Modifier.fillMaxSize(), "manual-moment-preview-$id",
            if (LocalThumbnailTileSettings.current.cropToFill) ContentScale.Crop else ContentScale.Fit)
        Surface(Modifier.padding(8.dp).clearAndSetSemantics { }, shape = CircleShape,
            color = GalleryOverlayTokens.ControlSurface, contentColor = GalleryOverlayTokens.Content) {
            Box(Modifier.defaultMinSize(28.dp, 28.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                Text("${index + 1}", style = MaterialTheme.typography.labelLarge)
            }
        }
        AnimatedVisibility(isCover, Modifier.align(Alignment.BottomStart).padding(5.dp).clearAndSetSemantics { },
            enter = fadeIn(), exit = fadeOut()) {
            ManualMomentCoverLabel(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        }
        AnimatedVisibility(count > 1, Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) { Box(
            Modifier.size(48.dp).testTag("manual-moment-remove-$id")
                .clickable(remember { MutableInteractionSource() }, indication = null, enabled = photos.enabled,
                    role = Role.Button, onClickLabel = null) { photos.onRemove(id) }
                .semantics { contentDescription = "$remove, $description" },
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = CircleShape, color = GalleryOverlayTokens.ControlSurface, contentColor = GalleryOverlayTokens.Content) {
                Icon(GalleryIcons.Close, contentDescription = null, Modifier.padding(6.dp).size(16.dp))
            }
        } }
        GalleryDropdownMenu(menu && canMove, onDismissRequest = { menu = false }) {
            if (!isCover) GalleryMenuItem(useAsCover, onClick = { menu = false; photos.onCover(id) },
                testTag = "manual-moment-cover-$id")
            GalleryMenuItem(before, onClick = { menu = false; onMoveTo(index - 1) }, enabled = index > 0,
                testTag = "manual-moment-up-$id")
            GalleryMenuItem(after, onClick = { menu = false; onMoveTo(index + 1) }, enabled = index < count - 1,
                testTag = "manual-moment-down-$id")
        }
    }
}

@Composable
internal fun ManualMomentImage(
    media: TimelineMedia?,
    size: Int,
    loadImage: ManualMomentImageLoader,
    modifier: Modifier,
    tag: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    key(media?.key, media?.generationModified) {
        var failed by remember { mutableStateOf(false) }
        val bitmap by produceState<ImageBitmap?>(null) {
            if (media != null && media.kind == MediaKind.Image && !media.isTrashed) try {
                value = loadImage(media, size)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null; failed = true }
        }
        Box(modifier, contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image != null) Image(image, contentDescription = null, contentScale = contentScale,
                modifier = Modifier.fillMaxSize().then(if (tag != null) Modifier.testTag(tag) else Modifier))
            else if (failed) BrokenMediaPlate(isVideo = false)
            else Icon(GalleryIcons.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp))
        }
    }
}
