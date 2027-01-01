package com.librestatic.lightforge.feature.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** The stack of the photo on screen and what can be done with it. */
class ViewerStackUi(
    val stack: ViewerStack,
    /** A change is being saved: the menu's changes wait for it. */
    val busy: Boolean = false,
    val onSetMain: (TimelineMedia) -> Unit,
    /** Already confirmed by the person: everything but this photo goes to the trash. */
    val onKeepOnly: (TimelineMedia) -> Unit,
    val onRemove: (TimelineMedia) -> Unit,
    val onUngroup: () -> Unit,
    val onSelectSeveral: () -> Unit,
    val onManage: () -> Unit,
)

/**
 * The photos of a stack, just above the viewer's actions. The one on screen is bigger and shares a capsule
 * with the stack's menu; a tap on another one shows it in place.
 */
@Composable
internal fun PhotoStackStrip(
    ui: ViewerStackUi?,
    current: MediaKey?,
    thumbnailLoader: ThumbnailLoader?,
    onSelect: (ViewerMedia) -> Unit,
    modifier: Modifier = Modifier,
    /** Lower thumbnails for a short window. */
    compact: Boolean = false,
) {
    // Holds the last stack so the strip can leave with its photos still on it.
    val last = remember { arrayOfNulls<ViewerStackUi>(1) }
    if (ui != null) last[0] = ui
    val reducedMotion = rememberGalleryReducedMotion()
    AnimatedVisibility(
        visible = ui != null,
        modifier = modifier,
        enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
        exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically(),
    ) {
        val shown = ui ?: last[0]
        if (shown != null) {
            key(shown.stack.id) {
                StackThumbnails(shown, current, thumbnailLoader, onSelect, compact, reducedMotion, enabled = ui != null)
            }
        }
    }
}

@Composable
private fun StackThumbnails(
    ui: ViewerStackUi,
    current: MediaKey?,
    thumbnailLoader: ThumbnailLoader?,
    onSelect: (ViewerMedia) -> Unit,
    compact: Boolean,
    reducedMotion: Boolean,
    enabled: Boolean,
) {
    val photos = ui.stack.photos
    val selectedIndex = photos.indexOfFirst { it.key == current }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex.coerceAtLeast(0))
    val selectedWidth = with(LocalDensity.current) { (SelectedThumbnailWidth + MenuDotsWidth).toPx() }
    val placed = remember { booleanArrayOf(false) }
    LaunchedEffect(selectedIndex, photos.size) {
        if (selectedIndex < 0) return@LaunchedEffect
        val layout = snapshotFlow { listState.layoutInfo }.first { it.viewportSize.width > 0 }
        // The offset that leaves the photo in the middle; the list itself stops at both ends.
        val offset = -((layout.viewportSize.width - selectedWidth) / 2f - layout.beforeContentPadding).roundToInt()
        if (placed[0] && !reducedMotion) {
            listState.animateScrollToItem(selectedIndex, offset)
        } else {
            listState.scrollToItem(selectedIndex, offset)
        }
        placed[0] = true
    }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).selectableGroup().testTag("photo-stack-strip"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(photos, key = { _, photo -> photo.viewerId }) { index, photo ->
            StackThumbnail(
                ui = ui,
                photo = photo,
                position = index + 1,
                selected = index == selectedIndex,
                thumbnailLoader = thumbnailLoader,
                onSelect = onSelect,
                compact = compact,
                reducedMotion = reducedMotion,
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun StackThumbnail(
    ui: ViewerStackUi,
    photo: TimelineMedia,
    position: Int,
    selected: Boolean,
    thumbnailLoader: ThumbnailLoader?,
    onSelect: (ViewerMedia) -> Unit,
    compact: Boolean,
    reducedMotion: Boolean,
    enabled: Boolean,
) {
    val isMain = photo.key == ui.stack.main
    val description = stringResource(
        if (isMain) R.string.photo_stack_position_main else R.string.photo_stack_position,
        position,
        ui.stack.photos.size,
    )
    val growth by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "stack thumbnail",
    )
    // A springy spec may overshoot; sizes must not go below nothing.
    val fraction = growth.coerceIn(0f, 1f)
    val height = lerp(if (compact) 40.dp else 44.dp, if (compact) 48.dp else 56.dp, fraction)
    val capsule = stackCapsuleColors()
    val ring = CapsuleRing * fraction
    // One light capsule holds the photo and its menu, so both read as one control over any photo.
    Box(
        Modifier
            .width(lerp(TouchTarget, SelectedThumbnailWidth + MenuDotsWidth, fraction))
            .height(if (compact) TouchTarget else 56.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(height)
                .background(capsule.container.copy(alpha = fraction), RoundedCornerShape(12.dp)),
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(lerp(TouchTarget, SelectedThumbnailWidth, fraction))
                .fillMaxHeight()
                .selectable(selected = selected, enabled = enabled, role = Role.Tab) { if (!selected) onSelect(photo) }
                .semantics { contentDescription = description }
                .testTag("photo-stack-item-$position"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(lerp(40.dp, SelectedThumbnailWidth, fraction))
                    .height(height)
                    .padding(ring)
                    .clip(RoundedCornerShape(12.dp - ring)),
            ) {
                MediaThumbnail(media = photo, thumbnailLoader = thumbnailLoader, modifier = Modifier.fillMaxSize())
                if (isMain) {
                    Icon(
                        PhotoStackIcons.Main,
                        contentDescription = null,
                        tint = GalleryOverlayTokens.Content,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .background(GalleryOverlayTokens.ControlSurface, RoundedCornerShape(6.dp))
                            .padding(2.dp)
                            .size(16.dp),
                    )
                }
            }
        }
        if (selected) {
            StackMenuButton(ui, photo, isMain, enabled, capsule.content.copy(alpha = fraction), Modifier.align(Alignment.CenterEnd))
        }
    }
}

private class StackCapsuleColors(val container: Color, val content: Color)

/** Light in both themes, always as a matching pair. */
@Composable
private fun stackCapsuleColors(): StackCapsuleColors {
    val colors = MaterialTheme.colorScheme
    return if (colors.surface.luminance() > 0.5f) {
        StackCapsuleColors(colors.surfaceContainerHigh, colors.onSurface)
    } else {
        StackCapsuleColors(colors.inverseSurface, colors.inverseOnSurface)
    }
}

/**
 * The dots take little room beside the photo. Their touch area is full size and reaches over the end of the photo,
 * which does nothing when tapped because it is the one on screen.
 */
@Composable
private fun StackMenuButton(
    ui: ViewerStackUi,
    photo: TimelineMedia,
    isMain: Boolean,
    enabled: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    var confirmKeepOnly by remember { mutableStateOf(false) }
    val label = stringResource(R.string.photo_stack_options)
    val canChange = enabled && !ui.busy
    fun choose(action: () -> Unit) {
        expanded = false
        action()
    }
    val interactions = remember { MutableInteractionSource() }
    Box(modifier) {
        ViewerTooltip(label, shortcut = null, above = true) {
            Box(
                Modifier
                    .size(TouchTarget)
                    .clickable(interactions, indication = null, enabled = enabled, role = Role.Button) { expanded = true }
                    .testTag("photo-stack-menu"),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    Modifier
                        .width(MenuDotsWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))
                        .indication(interactions, ripple(color = tint)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(GalleryIcons.More, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
                }
            }
        }
        GalleryDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier.testTag("photo-stack-options"),
        ) {
            GalleryMenuItem(
                text = stringResource(R.string.photo_stack_set_main),
                onClick = { choose { ui.onSetMain(photo) } },
                icon = PhotoStackIcons.Main,
                enabled = canChange && !isMain,
                testTag = "photo-stack-set-main",
            )
            GalleryMenuItem(
                text = stringResource(R.string.photo_stack_keep_only),
                onClick = { choose { confirmKeepOnly = true } },
                icon = GalleryIcons.Pin,
                enabled = canChange,
                testTag = "photo-stack-keep-only",
            )
            GalleryMenuItem(
                text = stringResource(R.string.photo_stack_remove),
                onClick = { choose { ui.onRemove(photo) } },
                icon = Icons.Outlined.RemoveCircleOutline,
                enabled = canChange,
                testTag = "photo-stack-remove",
            )
            GalleryMenuDivider()
            GalleryMenuItem(
                text = stringResource(R.string.photo_stack_ungroup),
                onClick = { choose(ui.onUngroup) },
                icon = PhotoStackIcons.Ungroup,
                enabled = canChange,
                testTag = "photo-stack-ungroup",
            )
            GalleryMenuItem(
                text = stringResource(R.string.photo_stack_select_several),
                onClick = { choose(ui.onSelectSeveral) },
                icon = GalleryIcons.GridView,
                testTag = "photo-stack-select",
            )
            GalleryMenuItem(
                text = stringResource(R.string.photo_stack_manage),
                onClick = { choose(ui.onManage) },
                icon = GalleryIcons.Settings,
                testTag = "photo-stack-manage",
            )
        }
    }
    if (confirmKeepOnly) {
        val count = ui.stack.othersThan(photo.key).size
        AlertDialog(
            modifier = Modifier.testTag("photo-stack-keep-only-dialog"),
            onDismissRequest = { confirmKeepOnly = false },
            title = { Text(pluralStringResource(R.plurals.photo_stack_keep_only_title, count, count)) },
            text = { Text(stringResource(R.string.photo_stack_keep_only_body)) },
            confirmButton = {
                TextButton(
                    onClick = { confirmKeepOnly = false; ui.onKeepOnly(photo) },
                    enabled = canChange,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("photo-stack-keep-only-confirm"),
                ) { Text(stringResource(R.string.photo_stack_keep_only_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmKeepOnly = false }) { Text(stringResource(R.string.viewer_cancel)) }
            },
        )
    }
}

/** Says that the photo on screen is the one that stands for its stack. */
@Composable
internal fun MainPhotoChip(visible: Boolean, modifier: Modifier = Modifier) {
    val reducedMotion = rememberGalleryReducedMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reducedMotion) EnterTransition.None else fadeIn(),
        exit = if (reducedMotion) ExitTransition.None else fadeOut(),
    ) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.testTag("photo-stack-main-chip"),
        ) {
            Row(
                Modifier.padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(PhotoStackIcons.Main, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.photo_stack_main_photo),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val TouchTarget = 48.dp
private val SelectedThumbnailWidth = 56.dp
private val MenuDotsWidth = 24.dp

/** How much of the capsule shows around the photo. */
private val CapsuleRing = 2.dp
