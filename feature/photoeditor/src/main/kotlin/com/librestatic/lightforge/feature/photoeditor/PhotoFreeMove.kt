package com.librestatic.lightforge.feature.photoeditor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/**
 * Whether the photo can be moved past the edges of the screen, in every tool. Off, it stops at its own edges, for
 * people who would lose it by accident.
 */
@Stable
class PhotoFreeMove(private val state: State<Boolean>, val onChange: (Boolean) -> Unit) {
    constructor(state: MutableState<Boolean>) : this(state, { state.value = it })

    val enabled: Boolean get() = state.value
}

/** The app's setting; without one the editor keeps the choice only while it is open. */
val LocalPhotoFreeMove = staticCompositionLocalOf<PhotoFreeMove?> { null }

/** The same switch as in the app's settings, at hand while editing. */
@Composable
internal fun FreeMoveSetting(freeMove: PhotoFreeMove) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(freeMove.enabled, role = Role.Switch, onValueChange = freeMove.onChange)
            .testTag("photo-editor-free-move"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Md),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.photo_editor_free_move), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.photo_editor_free_move_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(freeMove.enabled, onCheckedChange = null)
    }
}
