package com.librestatic.lightforge.feature.videoeditor

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.GallerySnackbarHost

/** Shows the result of an action like the rest of the app does: once, and it leaves by itself. */
@Composable
internal fun VideoEditorNotice(message: String?, modifier: Modifier = Modifier) {
    val host = remember { SnackbarHostState() }
    // Turning the phone rebuilds the editor, and a notice already seen must not come back with it.
    var seen by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message == null) seen = null
        else if (message != seen) {
            val brief = message.length <= BriefNoticeLength
            host.showSnackbar(
                message,
                withDismissAction = !brief,
                duration = if (brief) SnackbarDuration.Short else SnackbarDuration.Long,
            )
            seen = message
        }
    }
    GallerySnackbarHost(host, modifier)
}

/** Longer notices explain a problem: they stay longer and can be closed. */
private const val BriefNoticeLength = 40
