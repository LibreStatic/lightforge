package com.librestatic.lightforge.core.designsystem

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * A media editor preview's layout controls, grouped in its top-start corner: one button cycling the
 * editor's arrangements (hidden when there is no choice) and the expand/collapse content toggle.
 * Test tags are `"$testTagPrefix-layout-switch"` and `"$testTagPrefix-fill-toggle"`.
 */
@Composable
fun BoxScope.MediaEditorLayoutButtons(
    showFill: Boolean,
    fill: Boolean,
    onFillChange: (Boolean) -> Unit,
    onArrangementChange: (MediaEditorArrangement) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
) {
    val layout = LocalMediaEditorLayout.current
    val arrangements = layout?.arrangements.orEmpty()
    val next = nextMediaEditorArrangement(layout?.arrangement, arrangements)
    val switchTo = next.takeIf { arrangements.size > 1 }
    if (switchTo == null && !showFill) return
    Column(
        modifier.align(Alignment.TopStart).padding(GallerySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
    ) {
        if (switchTo != null) {
            val currentName = stringResource(layout?.arrangement.label())
            FilledTonalIconButton(
                onClick = { onArrangementChange(switchTo) },
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier
                    .testTag("$testTagPrefix-layout-switch")
                    .semantics { stateDescription = currentName },
            ) {
                Icon(GalleryIcons.SplitScreen, contentDescription = stringResource(R.string.media_editor_change_layout))
            }
        }
        if (showFill) {
            FilledTonalIconToggleButton(
                checked = fill,
                onCheckedChange = onFillChange,
                shapes = IconButtonDefaults.toggleableShapes(),
                modifier = Modifier.testTag("$testTagPrefix-fill-toggle"),
            ) {
                Icon(
                    if (fill) GalleryIcons.CollapseContent else GalleryIcons.ExpandContent,
                    contentDescription = stringResource(
                        if (fill) R.string.media_editor_fit_preview else R.string.media_editor_fill_preview,
                    ),
                )
            }
        }
    }
}

@StringRes
private fun MediaEditorArrangement?.label(): Int = when (this) {
    MediaEditorArrangement.StackedTall -> R.string.media_editor_layout_stacked_tall
    MediaEditorArrangement.Beside -> R.string.media_editor_layout_beside
    MediaEditorArrangement.Stacked, null -> R.string.media_editor_layout_stacked
}
