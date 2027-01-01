package com.librestatic.lightforge.core.designsystem

import android.content.ClipData
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlin.math.roundToInt

/** What a drag out of the app carries: the clip, its DRAG_FLAG_* flags and how many items it holds. */
class DragOutPayload(val clip: ClipData, val flags: Int, val count: Int) {
    /** Without its flags other apps never see the drag, so they must not land in `localState`, the second argument. */
    internal fun transferData() = DragAndDropTransferData(clipData = clip, flags = flags)
}

/** Resolves the media a drag out of one tile carries; the app provides it through [LocalMediaDragOutProvider]. */
fun interface MediaDragOutProvider {
    /**
     * The payload for a drag that starts on the tile of [key]; a [selected] tile carries the whole
     * selection, an unselected one only itself. Null when nothing can be dragged out.
     */
    suspend fun payload(key: MediaKey, kind: MediaKind, selected: Boolean): DragOutPayload?
}

/** Null (the default) turns every media tile's drag out off, as in previews and tests. */
val LocalMediaDragOutProvider = staticCompositionLocalOf<MediaDragOutProvider?> { null }

/** How a pointer starts a drag out of a tile. */
enum class DragOutArming { Immediate, LongPress, None }

/**
 * A mouse or stylus drags at once (after the touch slop). A finger drags after a long press, and only
 * on a tile that is already selected ([touchArmed]) and where touch is allowed, so the long press of an
 * unselected tile still selects it and a swipe on it still scrolls.
 */
fun dragOutArming(pointer: PointerType, touchArmed: Boolean, touchAllowed: Boolean = true): DragOutArming = when {
    pointer == PointerType.Mouse || pointer == PointerType.Stylus -> DragOutArming.Immediate
    touchAllowed && touchArmed -> DragOutArming.LongPress
    else -> DragOutArming.None
}

/**
 * Whether a long press on a tile may toggle its selection. When a drag out is available, a long press on an
 * already selected tile belongs to the drag, so it must never deselect it.
 */
fun longPressTogglesSelection(tileSelected: Boolean, dragOutAvailable: Boolean): Boolean = !(tileSelected && dragOutAvailable)

/** The count on the drag shadow's badge: none for a single item, "99+" from 100 on. */
fun dragOutBadgeLabel(count: Int): String? = when {
    count <= 1 -> null
    count > 99 -> "99+"
    else -> count.toString()
}

/**
 * Makes a media tile a drag source for other apps (Files, Gmail, Keep). The tile reads the provider from
 * [LocalMediaDragOutProvider]; without one it is left untouched. [enabled] may change while a finger is
 * down. See [mediaDragOutSource] for the gesture rules; [thumbnail] draws the drag shadow.
 */
@Composable
fun Modifier.mediaDragOut(
    key: MediaKey,
    kind: MediaKind,
    selected: Boolean,
    thumbnail: Bitmap?,
    enabled: Boolean = true,
    touchAllowed: Boolean = true,
): Modifier {
    val provider = LocalMediaDragOutProvider.current
    if (provider == null) return this
    return mediaDragOutSource(
        touchArmed = selected,
        enabled = enabled,
        touchAllowed = touchAllowed,
        thumbnail = thumbnail,
        payload = { provider.payload(key, kind, selected) },
    )
}

/**
 * The drag source itself. [payload] is awaited once the gesture arms (so copies without location can be
 * prepared first) and the system drag starts only if the pointer is still down and it returned an item.
 *
 * When [enabled] is false the source stays in place and just never arms. Removing it instead would cancel
 * the gesture in progress on everything inside it, such as a text selection being extended on a photo.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.mediaDragOutSource(
    touchArmed: Boolean,
    thumbnail: Bitmap?,
    enabled: Boolean = true,
    touchAllowed: Boolean = true,
    payload: suspend () -> DragOutPayload?,
): Modifier {
    val currentPayload = rememberUpdatedState(payload)
    val armed = rememberUpdatedState(touchArmed)
    val active = rememberUpdatedState(enabled)
    val shadowBitmap = rememberUpdatedState(thumbnail)
    var shadowCount by remember { mutableIntStateOf(1) }
    val measurer = rememberTextMeasurer()
    val placeholder = MaterialTheme.colorScheme.surfaceContainerHighest
    val badge = MaterialTheme.colorScheme.primaryContainer
    val onBadge = MaterialTheme.colorScheme.onPrimaryContainer
    val style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, textAlign = TextAlign.Center)
    return dragAndDropSource(
        drawDragDecoration = {
            drawMediaDragShadow(shadowBitmap.value?.asImageBitmap(), shadowCount, placeholder, badge, onBadge, measurer, style)
        },
        block = {
            while (true) {
                val started = awaitPointerEventScope {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val arming = if (active.value) dragOutArming(down.type, armed.value, touchAllowed) else DragOutArming.None
                    val pointer = when (arming) {
                        DragOutArming.Immediate -> awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        // Consumed so the grid's drag-select does not also treat this long press as its own.
                        DragOutArming.LongPress -> awaitLongPressOrCancellation(down.id)?.also { it.consume() }
                        DragOutArming.None -> null
                    }
                    if (pointer == null) waitForAllPointersUp()
                    pointer != null
                }
                if (!started) continue
                val carried = currentPayload.value() ?: continue
                shadowCount = carried.count
                val held = awaitPointerEventScope { currentEvent.changes.any { it.pressed } }
                if (held) startTransfer(carried.transferData())
            }
        },
    )
}

private val BadgeHeight = 24.dp

/**
 * The drag shadow, as large as the dragged tile: the thumbnail (a surface placeholder while it loads) with a count badge in the
 * primaryContainer/onPrimaryContainer pair when more than one item is dragged.
 */
fun DrawScope.drawMediaDragShadow(
    thumbnail: ImageBitmap?,
    count: Int,
    placeholder: Color,
    badge: Color,
    onBadge: Color,
    measurer: TextMeasurer,
    style: TextStyle,
) {
    val side = size.minDimension
    val radius = CornerRadius(12.dp.toPx())
    drawRoundRect(placeholder, size = Size(side, side), cornerRadius = radius)
    if (thumbnail != null && thumbnail.width > 0 && thumbnail.height > 0) {
        // Centre-crop the thumbnail into the square, like the tiles do.
        val crop = minOf(thumbnail.width, thumbnail.height)
        val clipPath = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, side, side, radius))
        }
        clipPath(clipPath) {
            drawImage(
                thumbnail,
                srcOffset = androidx.compose.ui.unit.IntOffset((thumbnail.width - crop) / 2, (thumbnail.height - crop) / 2),
                srcSize = IntSize(crop, crop),
                dstSize = IntSize(side.roundToInt(), side.roundToInt()),
            )
        }
    }
    val label = dragOutBadgeLabel(count) ?: return
    val text = measurer.measure(label, style)
    val height = BadgeHeight.toPx()
    val width = maxOf(height, text.size.width + 12.dp.toPx())
    val clamped = Offset(side - width - 4.dp.toPx(), 4.dp.toPx())
    drawRoundRect(badge, topLeft = clamped, size = Size(width, height), cornerRadius = CornerRadius(height / 2))
    drawText(
        text,
        color = onBadge,
        topLeft = Offset(clamped.x + (width - text.size.width) / 2, clamped.y + (height - text.size.height) / 2),
    )
}

private suspend fun AwaitPointerEventScope.waitForAllPointersUp() {
    // Not awaitAllPointersUp(), which the foundation keeps internal.
    do {
        val event = awaitPointerEvent(PointerEventPass.Final)
    } while (event.changes.any { it.pressed })
}
