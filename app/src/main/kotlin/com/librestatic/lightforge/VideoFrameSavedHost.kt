package com.librestatic.lightforge

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.model.MediaKey

/**
 * Shows the result of a "Save frame" action: "Frame saved" with a View action that opens the new
 * still, or a failure message. [inVideoEditor] hides the action where opening another item would abandon
 * the current screen (the video editor).
 */
@Composable
internal fun VideoFrameSavedHost(
    viewModel: GalleryViewModel,
    snackbarHostState: SnackbarHostState,
    inVideoEditor: Boolean,
    onViewerOpened: () -> Unit,
) {
    val results = viewModel.savedVideoFrame
    val canView = { !inVideoEditor }
    val onView = { key: MediaKey -> viewModel.openMediaByKey(key); onViewerOpened() }
    val saved = stringResource(R.string.video_frame_saved)
    val failed = stringResource(R.string.video_frame_save_failed)
    val view = stringResource(R.string.video_frame_view)
    val currentCanView by rememberUpdatedState(canView)
    val currentOnView by rememberUpdatedState(onView)
    LaunchedEffect(results) {
        results.collect { result ->
            when (result) {
                is VideoFrameSaveResult.Saved -> {
                    val key = result.key?.takeIf { currentCanView() }
                    val outcome = snackbarHostState.showSnackbar(
                        message = saved,
                        actionLabel = key?.let { view },
                        duration = SnackbarDuration.Short,
                    )
                    if (outcome == SnackbarResult.ActionPerformed && key != null && currentCanView()) currentOnView(key)
                }
                is VideoFrameSaveResult.Failed -> snackbarHostState.showSnackbar(failed)
            }
        }
    }
}
