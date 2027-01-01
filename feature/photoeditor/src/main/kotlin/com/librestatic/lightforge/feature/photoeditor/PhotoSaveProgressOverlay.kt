package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.EditorSaveStage

/** Leaves the save running and closes the editor. Null where nothing provides it: the save then ends on screen. */
val LocalPhotoSaveInBackground = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The plain-words label of what a save is doing. */
@Composable
fun editorSaveStageLabel(stage: EditorSaveStage): String = stringResource(
    when (stage) {
        EditorSaveStage.Preparing -> R.string.photo_editor_saving_preparing
        EditorSaveStage.Saving -> R.string.photo_editor_saving_copy
        EditorSaveStage.AddingToLibrary -> R.string.photo_editor_saving_library
    },
)

/**
 * Covers the editor while a copy is saved: a scrim that swallows every touch and a card with the stage and a circular
 * indicator, determinate (with the percentage) only when [progress] carries an exact fraction.
 */
@Composable
fun PhotoSaveProgressOverlay(
    progress: EditorSaveProgress,
    showWaitHint: Boolean,
    modifier: Modifier = Modifier,
    onContinueInBackground: (() -> Unit)? = null,
) {
    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
            // The overlay is above the editor, so consuming here keeps every touch from it; the card still gets its own.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
            .testTag("photo-editor-saving-overlay"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 3.dp,
            modifier = Modifier.padding(24.dp).widthIn(max = 320.dp),
        ) {
            Column(
                Modifier.padding(horizontal = 28.dp, vertical = 24.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val fraction = progress.fraction
                Box(contentAlignment = Alignment.Center) {
                    if (fraction != null) {
                        CircularProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.size(56.dp).testTag("photo-editor-saving-determinate").semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                            },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                        Text(
                            stringResource(R.string.photo_editor_saving_percent, progress.percent ?: 0),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(56.dp).testTag("photo-editor-saving-indeterminate"),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
                Text(
                    editorSaveStageLabel(progress.stage),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                if (showWaitHint || onContinueInBackground != null) {
                    Text(
                        stringResource(
                            if (onContinueInBackground != null) R.string.photo_editor_saving_background_hint
                            else R.string.photo_editor_saving_wait,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("photo-editor-saving-hint"),
                    )
                }
                if (onContinueInBackground != null) {
                    FilledTonalButton(
                        onClick = onContinueInBackground,
                        // In the last stage the copy is about to open by itself.
                        enabled = progress.stage != EditorSaveStage.AddingToLibrary,
                        modifier = Modifier.testTag("photo-editor-saving-background"),
                    ) {
                        Text(stringResource(R.string.photo_editor_saving_background))
                    }
                }
            }
        }
    }
}
