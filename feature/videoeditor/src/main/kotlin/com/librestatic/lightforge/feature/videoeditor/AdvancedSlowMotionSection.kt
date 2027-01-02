package com.librestatic.lightforge.feature.videoeditor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/**
 * Whether something inside the section is in use, so it must not be hidden. Interpolation is on by
 * default and only changes the result when something is slowed down.
 */
internal fun isAdvancedSlowMotionInUse(state: VideoEditorContentState): Boolean =
    state.slowMotionSegments.isNotEmpty() ||
        state.slowMotionMarkInMillis != null ||
        (state.interpolateSlowMotion && state.speed < 1f)

/**
 * Open or closed state of the section. The editor holds it for the whole session, so switching tools
 * does not forget it. The section opens when its content comes into use and never closes by itself;
 * once the person toggles it, their choice wins.
 */
@Stable
internal class AdvancedSlowMotionState(userChoice: Boolean? = null, openedByUse: Boolean = false) {
    var userChoice by mutableStateOf(userChoice)
    var openedByUse by mutableStateOf(openedByUse)

    fun isExpanded(inUse: Boolean): Boolean = userChoice ?: (openedByUse || inUse)

    companion object {
        val Saver: Saver<AdvancedSlowMotionState, Any> = listSaver(
            save = { listOf(it.userChoice, it.openedByUse) },
            restore = { AdvancedSlowMotionState(it[0], it[1] == true) },
        )
    }
}

internal const val ADVANCED_SLOW_MOTION_TOGGLE_TEST_TAG = "advanced-slow-motion-toggle"

/** Collapsible "Advanced slow motion" group: interpolation, range marks and per-range speed and audio. */
@Composable
internal fun AdvancedSlowMotionSection(
    inUse: Boolean,
    state: AdvancedSlowMotionState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Latches use that appears later too, from shortcuts or undo/redo.
    SideEffect { if (inUse) state.openedByUse = true }
    val expanded = state.isExpanded(inUse)
    val title = stringResource(R.string.video_editor_advanced_slow_motion)
    val stateLabel = stringResource(if (expanded) R.string.video_editor_section_expanded else R.string.video_editor_section_collapsed)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = expanded, role = Role.Button, onValueChange = { state.userChoice = it })
                .semantics { stateDescription = stateLabel }
                .testTag(ADVANCED_SLOW_MOTION_TOGGLE_TEST_TAG),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                GalleryIcons.ExpandMore,
                contentDescription = null,
                modifier = Modifier.rotate(if (expanded) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) { content() }
        }
    }
}
