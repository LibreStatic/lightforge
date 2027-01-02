package com.librestatic.lightforge.feature.viewer

import android.content.pm.ActivityInfo
import android.os.Build
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import java.util.WeakHashMap

/**
 * Drives the host window's colour mode for the photo or slideshow on screen. [photoHdr] is the HDR
 * info of the page the user has settled on (null for SDR photos and videos; preloaded neighbours
 * must not be passed). The window goes HDR only when [ViewerColorModePolicy.decide] allows it,
 * otherwise wide gamut when [wideGamutFallback]. The previous mode is restored when the plan
 * changes or this leaves composition. On API 35+ the HDR headroom ramps up over
 * [ViewerColorModePolicy.RampMillis] and is reset to 0 on exit; API 34 only switches the mode.
 * Only one surface writes the window at a time: an [overlay] (the slideshow) takes it from the
 * viewer composed underneath and gives it back when it leaves (see [ViewerColorModeOwnership]).
 * Both modes render in FP16 (more GPU memory and power), so wrap only photo-showing surfaces.
 */
@Composable
fun ViewerColorModeEffect(
    photoHdr: HdrInfo?,
    hdrEnabled: Boolean,
    inPip: Boolean = false,
    wideGamutFallback: Boolean = true,
    overlay: Boolean = false,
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
    val view = LocalView.current
    // A viewer hosted in a Dialog draws in the dialog's window, not the activity's.
    val window = (view.parent as? DialogWindowProvider)?.window ?: activity?.window
    var ownsWindow by remember { mutableStateOf(false) }
    val appliedHeadroom = remember { mutableFloatStateOf(1f) }
    val ownership = activity?.let { ownershipFor(it) }
    val claim = remember(ownership, window, overlay) {
        window?.let {
            ViewerColorModeOwnership.Claim(AndroidColorModeWindow(it), if (overlay) 1 else 0) { owns -> ownsWindow = owns }
        }
    }
    DisposableEffect(ownership, claim) {
        if (ownership == null || claim == null) return@DisposableEffect onDispose {}
        ownership.add(claim, plan.mode)
        onDispose {
            ownership.remove(claim)
            ownsWindow = false
        }
    }
    SideEffect { if (claim != null) ownership?.update(claim, plan.mode) }
    val target = plan.targetHeadroom
    // Keyed on ownership too: a surface that gets the window back ramps its headroom again.
    LaunchedEffect(claim, ownsWindow, plan.mode, target) {
        if (!ownsWindow || plan.mode != ViewerColorMode.Hdr) {
            appliedHeadroom.floatValue = 1f
            return@LaunchedEffect
        }
        if (target <= 0f || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return@LaunchedEffect
        // A window handed over while in HDR keeps its headroom; ramping from 1 would dip the brightness.
        val from = maxOf(appliedHeadroom.floatValue, window?.desiredHdrHeadroom ?: 0f)
        Animatable(0f).animateTo(1f, tween(ViewerColorModePolicy.RampMillis, easing = LinearEasing)) {
            val headroom = ViewerColorModePolicy.rampHeadroom(from, target, value)
            appliedHeadroom.floatValue = headroom
            window?.desiredHdrHeadroom = headroom
        }
    }
}

/** One owner per activity, shared by its window and the windows of its dialogs. Main thread only. */
private val ownerships = WeakHashMap<android.app.Activity, ViewerColorModeOwnership>()

private fun ownershipFor(activity: android.app.Activity) = ownerships.getOrPut(activity) {
    ViewerColorModeOwnership { mode ->
        if (mode == ViewerColorMode.Hdr) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
    }
}

private data class AndroidColorModeWindow(val window: Window) : ColorModeWindow {
    override var colorMode: Int
        get() = window.colorMode
        set(value) {
            window.colorMode = value
        }

    override fun clearHdrHeadroom() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) window.desiredHdrHeadroom = 0f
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
