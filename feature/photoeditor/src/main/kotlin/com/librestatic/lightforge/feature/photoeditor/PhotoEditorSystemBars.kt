package com.librestatic.lightforge.feature.photoeditor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.ViewTreeObserver
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Light status and navigation bar icons while the editor is the current screen, whatever the theme, because its
 * backdrop is always dark.
 *
 * Call it from the screen host, above the animated content, and not from the editor: the photo viewer remembers the
 * icons it finds when it opens and puts them back when its exit animation ends. Up there the theme's icons return
 * before a viewer that replaces the editor looks at them, and checking before each frame wins over a viewer that
 * leaves after the editor has opened.
 */
@Composable
fun PhotoEditorSystemBars(active: Boolean) {
    val view = LocalView.current
    val lightTheme by rememberUpdatedState(MaterialTheme.colorScheme.surface.luminance() > 0.5f)
    DisposableEffect(view, active) {
        val window = view.context.findActivity()?.window
        if (!active || window == null) return@DisposableEffect onDispose { }
        val controller = WindowCompat.getInsetsController(window, view)
        fun apply(darkIcons: Boolean) {
            if (controller.isAppearanceLightStatusBars != darkIcons) controller.isAppearanceLightStatusBars = darkIcons
            if (controller.isAppearanceLightNavigationBars != darkIcons) controller.isAppearanceLightNavigationBars = darkIcons
        }
        val keep = ViewTreeObserver.OnPreDrawListener {
            apply(darkIcons = false)
            true
        }
        apply(darkIcons = false)
        val observer = view.viewTreeObserver
        observer.addOnPreDrawListener(keep)
        onDispose {
            (if (observer.isAlive) observer else view.viewTreeObserver).removeOnPreDrawListener(keep)
            apply(darkIcons = lightTheme)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Darkens a zoomed photo under the status bar, where a bright one would hide the light icons. */
@Composable
internal fun StatusBarScrim(canvas: PhotoCanvasState) {
    val bar = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    if (bar <= 0f) return
    Canvas(Modifier.fillMaxSize()) {
        val strength = statusBarScrimStrength(canvas.layout.photoBounds(canvas.transform), bar, size.width)
        if (strength <= 0f) return@Canvas
        val height = bar * 1.5f
        val shade = Color.Black.copy(alpha = StatusBarScrimAlpha * strength)
        drawRect(Brush.verticalGradient(0f to shade, 0.67f to shade, 1f to Color.Transparent, endY = height), size = Size(size.width, height))
    }
}

/** White icons keep 4.5:1 over pure white with this much black in between. */
private const val StatusBarScrimAlpha = 0.55f

/** 0 while the photo is clear of a status bar [bar] pixels high, 1 once it reaches halfway up it. */
internal fun statusBarScrimStrength(photo: Rect, bar: Float, width: Float): Float =
    if (photo.bottom <= 0f || photo.right <= 0f || photo.left >= width) 0f
    else ((bar - photo.top) / (bar / 2f)).coerceIn(0f, 1f)
