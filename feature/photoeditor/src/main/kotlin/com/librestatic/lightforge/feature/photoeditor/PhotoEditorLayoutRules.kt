package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.librestatic.lightforge.core.designsystem.MediaEditorLayoutTokens
import kotlin.math.max
import kotlin.math.min

/** Where the tools go: along the bottom, or along the end side. */
internal enum class PhotoToolsShape { Strip, Rail }

/** How much of the tools shows: with the active tool's options, only the tools, or just the button that brings them back. */
internal enum class PhotoToolsVisibility {
    Open, ToolsOnly, Hidden;

    /** What the fold button leads to. */
    fun folded(): PhotoToolsVisibility = if (this == Open) ToolsOnly else Hidden
}

/** By the window's shape only, never the device: a strip when it is clearly taller than wide, else a rail. */
internal fun photoToolsShape(width: Float, height: Float): PhotoToolsShape =
    if (height > 0f && width / height < MediaEditorLayoutTokens.PortraitAspect) PhotoToolsShape.Strip else PhotoToolsShape.Rail

/** Sizes in pixels of what surrounds the photo; [tools] and [options] are thicknesses towards the photo. */
internal data class PhotoChromeSizes(
    val topRow: Float,
    /** Room for the zoom controls under the top row, given only when there is some to spare. */
    val zoomRow: Float,
    val tools: Float,
    /** Room kept for the options whatever the tool, so the photo stays still while people change tools. */
    val optionsReserve: Float,
    /** The room the options on screen really take. */
    val options: Float,
    /** How tall the options beside a rail are; 0 while unknown. */
    val railOptionsHeight: Float = 0f,
)

/** The photo is fitted in the middle of [viewport]; [fixed] is false when the controls cover some of it. */
internal data class PhotoPlacement(val viewport: Rect, val fixed: Boolean)

/**
 * Fits a photo of [aspect] (width/height, null while unknown) in the whole [window] and then slides it into what the
 * controls leave free, without making it smaller. When strip (or rail) and options fit in the space the photo does not
 * use they are fixed there; otherwise they float over it.
 *
 * @param safe the part of the window free of system bars and cutouts.
 * @param keepClear makes the photo smaller instead, so that nothing covers it: the crop handles must all be reachable.
 */
internal fun photoPlacement(
    window: Size,
    safe: Rect,
    aspect: Float?,
    shape: PhotoToolsShape,
    sizes: PhotoChromeSizes,
    keepClear: Boolean = false,
    endIsLeft: Boolean = false,
): PhotoPlacement {
    val strip = shape == PhotoToolsShape.Strip
    val topNeed = safe.top + sizes.topRow
    val farInset = when {
        strip -> window.height - safe.bottom
        endIsLeft -> safe.left
        else -> window.width - safe.right
    }
    // With the tools hidden the photo may use the inset too.
    val toolsNeed = if (sizes.tools > 0f) farInset + sizes.tools else 0f
    if (keepClear) {
        val end = max(toolsNeed, farInset) + sizes.optionsReserve
        val viewport = when {
            strip -> Rect(safe.left, topNeed, safe.right, max(topNeed + 1f, window.height - end))
            endIsLeft -> Rect(min(end, safe.right - 1f), topNeed, safe.right, max(topNeed + 1f, safe.bottom))
            else -> Rect(safe.left, topNeed, max(safe.left + 1f, window.width - end), max(topNeed + 1f, safe.bottom))
        }
        // The options beside a rail are short in a near-square window: above them there may be more room than next to them.
        val above = Rect(
            if (endIsLeft) max(toolsNeed, farInset) else safe.left,
            topNeed,
            if (endIsLeft) safe.right else window.width - max(toolsNeed, farInset),
            safe.bottom - sizes.railOptionsHeight,
        )
        val roomier = !strip && sizes.railOptionsHeight > 0f && fittedArea(above, aspect) > fittedArea(viewport, aspect)
        return PhotoPlacement(if (roomier) above else viewport, fixed = true)
    }
    val known = aspect != null && aspect > 0f && window.width > 0f && window.height > 0f
    val fittedWidth = if (known) min(window.width, window.height * aspect!!) else window.width
    val fittedHeight = if (known) min(window.height, window.width / aspect!!) else window.height
    val freeHeight = window.height - fittedHeight
    val top = min(topNeed, freeHeight)
    if (strip) {
        val free = freeHeight - top
        val bottom = min(toolsNeed + sizes.optionsReserve, free)
        val zoom = min(sizes.zoomRow, free - bottom)
        return PhotoPlacement(
            Rect(0f, top + zoom, window.width, window.height - bottom),
            fixed = free + 0.5f >= toolsNeed + sizes.options,
        )
    }
    val start = min(if (endIsLeft) window.width - safe.right else safe.left, window.width - fittedWidth)
    val free = window.width - fittedWidth - start
    val end = min(toolsNeed + sizes.optionsReserve, free)
    val viewport = if (endIsLeft) Rect(end, top, window.width - start, window.height) else Rect(start, top, window.width - end, window.height)
    return PhotoPlacement(viewport, fixed = free + 0.5f >= toolsNeed + sizes.options)
}

private fun fittedArea(room: Rect, aspect: Float?): Float {
    if (room.width <= 0f || room.height <= 0f) return 0f
    if (aspect == null || aspect <= 0f) return room.width * room.height
    val width = min(room.width, room.height * aspect)
    return width * width / aspect
}

/**
 * The controls to make see-through: those with a pressed pointer (within [margin]) under them in this gesture. They stay
 * so until every pointer lifts, so a stroke that goes in and out does not make them blink.
 */
internal fun <K> controlsUnderPointers(current: Set<K>, bounds: Map<K, Rect>, pointers: List<Offset>, margin: Float): Set<K> {
    if (pointers.isEmpty()) return emptySet()
    return current + bounds.filterValues { rect -> pointers.any { rect.inflate(margin).contains(it) } }.keys
}
