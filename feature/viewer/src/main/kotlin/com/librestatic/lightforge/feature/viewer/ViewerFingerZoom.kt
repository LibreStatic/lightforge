package com.librestatic.lightforge.feature.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import com.librestatic.lightforge.core.designsystem.ZoomPanState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Zoom with one finger: a second tap that stays down and moves up or down. The viewer recognises it
 * and the photo or video on screen, which owns the zoom, registers here to follow it.
 */
internal class ViewerFingerZoom {
    private var target: Target? = null

    fun zoomBy(focus: Offset, center: Offset, factor: Float) {
        target?.zoomBy(focus, center, factor)
    }

    fun end(center: Offset) {
        target?.end(center)
    }

    private inner class Target(
        private val zoom: ZoomPanState,
        private val scope: CoroutineScope,
        private val maxZoom: () -> Float,
        private val locksPager: (Float) -> Boolean,
        private val onZoomedChange: (Boolean) -> Unit,
    ) {
        fun zoomBy(focus: Offset, center: Offset, factor: Float) {
            scope.launch {
                zoom.applyGesture(center, focus, Offset.Zero, factor, 1f, maxZoom())
                onZoomedChange(locksPager(zoom.currentScale))
            }
        }

        fun end(center: Offset) {
            scope.launch {
                // As after a pinch: hardly any zoom goes back to none.
                if (zoom.isZoomed || zoom.currentScale <= 1f) return@launch
                zoom.zoomTo(center, 1f, null, maxZoom())
                onZoomedChange(false)
            }
        }
    }

    @Composable
    fun Follow(
        zoom: ZoomPanState,
        maxZoom: Float,
        locksPager: (Float) -> Boolean,
        onZoomedChange: (Boolean) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val latestMaxZoom by rememberUpdatedState(maxZoom)
        val latestLocksPager by rememberUpdatedState(locksPager)
        val latestOnZoomedChange by rememberUpdatedState(onZoomedChange)
        DisposableEffect(zoom) {
            val mine = Target(zoom, scope, { latestMaxZoom }, { latestLocksPager(it) }, { latestOnZoomedChange(it) })
            target = mine
            onDispose { if (target === mine) target = null }
        }
    }
}
