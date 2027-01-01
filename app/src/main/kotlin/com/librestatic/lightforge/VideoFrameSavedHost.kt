package com.librestatic.lightforge

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource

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
    val saved = stringResource(R.string.video_frame_saved)
    val failed = stringResource(R.string.video_frame_save_failed)
    val unavailable = stringResource(R.string.viewer_action_unavailable)
    val view = stringResource(R.string.video_frame_view)
    val currentCanView by rememberUpdatedState(canView)
    val currentOnView by rememberUpdatedState(onViewerOpened)
    LaunchedEffect(results) {
        results.collect { result ->
            when (result) {
                is VideoFrameSaveResult.Saved -> {
                    val candidate = if (currentCanView()) viewModel.savedFrameMedia(result) else null
                    val outcome = snackbarHostState.showSnackbar(
                        message = saved,
                        actionLabel = candidate?.let { view },
                        duration = SnackbarDuration.Short,
                    )
                    if (outcome == SnackbarResult.ActionPerformed && candidate != null && currentCanView()) {
                        val media = viewModel.savedFrameMedia(result)
                        if (media != null && media.generationModified == candidate.generationModified && currentCanView()) {
                            viewModel.openMedia(media)
                            currentOnView()
                        } else if (currentCanView()) {
                            snackbarHostState.showSnackbar(unavailable)
                        }
                    }
                }
                is VideoFrameSaveResult.Failed -> snackbarHostState.showSnackbar(failed)
            }
        }
    }
}
