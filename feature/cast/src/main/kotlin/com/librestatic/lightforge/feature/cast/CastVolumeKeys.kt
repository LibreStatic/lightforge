package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.media.session.MediaController
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/** Sends this window's volume keys to the TV while one is casting, even when it is paused. Runs until cancelled. */
suspend fun Window.followCastVolumeKeys(context: Context) {
    CastController.mediaSession.collect { token -> mediaController = token?.let { MediaController(context, it) } }
}

/** The same for the dialog window this composable is in, which gets the keys instead of the screen behind it. */
@Composable
internal fun CastDialogVolumeKeys() {
    val view = LocalView.current
    val token by CastController.mediaSession.collectAsState()
    DisposableEffect(view, token) {
        val window = view.dialogWindow()
        window?.mediaController = token?.let { MediaController(view.context, it) }
        onDispose { window?.mediaController = null }
    }
}

private fun View.dialogWindow(): Window? =
    generateSequence(this as Any?) { (it as? View)?.parent }.firstNotNullOfOrNull { (it as? DialogWindowProvider)?.window }
