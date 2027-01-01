package com.librestatic.lightforge

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.librestatic.lightforge.feature.photoeditor.LocalPhotoEditorPlaceholder
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** What the editors put around a picture: the same neutral dark grey as their own stage. */
internal val EditorBackdrop = Color(0xFF1E1E1E)
private val OnEditorBackdrop = Color(0xFFE6E6E6)

/** An editor that is still getting ready: the picture is there at once, and a way out. */
@Composable
internal fun EditorOpening(picture: Bitmap?, onBack: () -> Unit) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SlowAfterMillis)
        slow = true
    }
    Box(Modifier.fillMaxSize().background(EditorBackdrop).testTag("editor-opening")) {
        if (picture != null && !picture.isRecycled) {
            Image(picture.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (slow) Box(Modifier.align(Alignment.Center)) { GalleryLoadingIndicator(color = OnEditorBackdrop) }
        IconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(8.dp)) {
            Icon(GalleryIcons.Close, stringResource(R.string.editor_opening_close), tint = OnEditorBackdrop)
        }
    }
}

/** Says in the app's usual notice that an editor did not open, after [onLeave] has gone back to the viewer. */
@Composable
internal fun EditorRefusedNotice(
    refused: Flow<EditorRefused>,
    snackbar: SnackbarHostState,
    onLeave: () -> Unit,
    onRetry: (EditorRefused) -> Unit,
) {
    val resources = LocalResources.current
    val latestLeave by rememberUpdatedState(onLeave)
    val latestRetry by rememberUpdatedState(onRetry)
    LaunchedEffect(refused) {
        refused.collect { event ->
            latestLeave()
            val result = snackbar.showSnackbar(
                message = resources.getString(
                    when {
                        event.retry == null && event.noLength -> R.string.editor_video_no_length
                        event.retry == null -> if (event.video) R.string.editor_video_cannot else R.string.editor_photo_cannot
                        else -> if (event.video) R.string.editor_video_not_ready else R.string.editor_photo_not_ready
                    },
                ),
                actionLabel = event.retry?.let { resources.getString(R.string.editor_retry) },
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) latestRetry(event)
        }
    }
}

/** Gives the photo editor the picture to hold on to until its preview is ready. */
@Composable
internal fun PhotoEditorPlaceholder(picture: Bitmap?, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalPhotoEditorPlaceholder provides picture?.takeUnless { it.isRecycled }?.asImageBitmap(),
        content = content,
    )
}

/** No light flash over a dark viewer while an editor has nothing of its own to draw yet. */
internal fun editorIsOpening(route: SurfaceRoute, noPhotoEditor: Boolean, noVideoEditor: Boolean) =
    route == SurfaceRoute.PhotoEditor && noPhotoEditor || route == SurfaceRoute.VideoEditor && noVideoEditor

private const val SlowAfterMillis = 300L
