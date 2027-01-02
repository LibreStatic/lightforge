package com.librestatic.lightforge.feature.viewer

import android.content.pm.ActivityInfo
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * Drives the host window's colour mode for the photo or slideshow on screen. [photoHdr] is the HDR
 * info of the page the user has settled on (null for SDR photos and videos; preloaded neighbours
 * must not be passed). The window goes HDR only when [ViewerColorModePolicy.decide] allows it,
 * otherwise wide gamut when [wideGamutFallback]. The previous mode is restored when the plan
 * changes or this leaves composition. On API 35+ the HDR headroom ramps up over
 * [ViewerColorModePolicy.RampMillis] and is reset to 0 on exit; API 34 only switches the mode.
 * Both modes render in FP16 (more GPU memory and power), so wrap only photo-showing surfaces.
 */
@Composable
fun ViewerColorModeEffect(
    photoHdr: HdrInfo?,
    hdrEnabled: Boolean,
    inPip: Boolean = false,
    wideGamutFallback: Boolean = true,
) {
    val context = LocalContext.current
    val activity = context.findViewerActivity()
    val configuration = LocalConfiguration.current
    val displayHdr = configuration.isScreenHdr
    val wideGamutScreen = configuration.isScreenWideColorGamut
    val displayMax = activity?.let(::displayHdrHeadroom)
    val plan = ViewerColorModePolicy.decide(
        sdk = Build.VERSION.SDK_INT,
        displayHdr = displayHdr,
        wideGamutScreen = wideGamutScreen,
        hdrEnabled = hdrEnabled,
        photoHdr = photoHdr,
        inPip = inPip,
        displayMaxHeadroom = displayMax,
        wideGamutFallback = wideGamutFallback,
    )
    val appliedHeadroom = remember { mutableFloatStateOf(1f) }
    DisposableEffect(activity, plan.mode) {
        val window = activity?.window
        if (plan.mode == ViewerColorMode.None || window == null) return@DisposableEffect onDispose {}
        val previous = window.colorMode
        window.colorMode = when (plan.mode) {
            ViewerColorMode.Hdr -> ActivityInfo.COLOR_MODE_HDR
            else -> ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
        }
        appliedHeadroom.floatValue = 1f
        onDispose {
            if (plan.mode == ViewerColorMode.Hdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.desiredHdrHeadroom = 0f
            }
            window.colorMode = previous
        }
    }
    val target = plan.targetHeadroom
    if (plan.mode == ViewerColorMode.Hdr && target > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        LaunchedEffect(activity, target) {
            val window = activity?.window ?: return@LaunchedEffect
            val from = appliedHeadroom.floatValue
            Animatable(0f).animateTo(1f, tween(ViewerColorModePolicy.RampMillis, easing = LinearEasing)) {
                val headroom = ViewerColorModePolicy.rampHeadroom(from, target, value)
                appliedHeadroom.floatValue = headroom
                window.desiredHdrHeadroom = headroom
            }
        }
    }
}

/**
 * Highest HDR/SDR ratio the panel can show (API 36+). Earlier releases only report the current
 * ratio, which sits near 1 at low brightness and would wrongly cap the ramp, so they return null.
 */
private fun displayHdrHeadroom(activity: android.app.Activity): Float? {
    if (Build.VERSION.SDK_INT < 36) return null
    // An activity without an attached display (headless hosts) throws here instead of returning null.
    val display = runCatching { activity.display }.getOrNull() ?: return null
    if (!display.isHdrSdrRatioAvailable) return null
    return display.highestHdrSdrRatio
}
