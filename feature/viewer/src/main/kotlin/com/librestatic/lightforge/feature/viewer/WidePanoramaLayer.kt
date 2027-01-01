package com.librestatic.lightforge.feature.viewer

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import com.librestatic.lightforge.core.preferences.GestureSettings

/** The zoom limit for opening a panorama filled, or null when panoramas open whole. */
internal fun GestureSettings.panoramaOpeningZoom(): Float? = photoMaxZoom.takeIf { panoramasFillScreen }

/**
 * Shows fit-to-screen content of [contentWidth] x [contentHeight] the way a panorama opens: filled to the
 * height at its left edge. Used by the still pictures that stand in for the photo (its preview and the
 * neighbouring pages), so they already look like the photo that replaces them. Other photos are unchanged, and
 * so is every photo when [maxScale] is null (see [panoramaOpeningZoom]).
 */
internal fun Modifier.widePanoramaPlacement(contentWidth: Int, contentHeight: Int, maxScale: Float?): Modifier =
    if (maxScale == null || !WidePanoramaPolicy.isWide(contentWidth.toFloat(), contentHeight.toFloat())) this
    else clipToBounds().graphicsLayer { placeWidePanorama(contentWidth, contentHeight, maxScale) }

/**
 * Applies the opening placement to this layer, measured from the layer's own size so it holds from the
 * first frame. Returns false, leaving the layer alone, when the content does not open filled.
 */
internal fun GraphicsLayerScope.placeWidePanorama(contentWidth: Int, contentHeight: Int, maxScale: Float): Boolean {
    val fill = WidePanoramaPolicy.fillScale(
        contentWidth.toFloat(), contentHeight.toFloat(), size.width, size.height, maxScale,
    )
    if (fill <= 1f) return false
    scaleX = fill
    scaleY = fill
    translationX = WidePanoramaPolicy.leadingEdgeOffset(contentWidth.toFloat(), contentHeight.toFloat(), size, fill)
    return true
}
