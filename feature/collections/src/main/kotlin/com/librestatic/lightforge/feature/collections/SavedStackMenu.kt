package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuDivider
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem

/** What a saved stack offers from the list, where a tap on it opens the viewer. */
@Composable
internal fun SavedStackMenu(
    stackId: String,
    canCompare: Boolean,
    enabled: Boolean,
    onCompare: () -> Unit,
    onRename: () -> Unit,
    onUnstack: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("saved-stack-menu-$stackId")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.stacks_more))
        }
        GalleryDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            GalleryMenuItem(
                text = stringResource(R.string.stacks_compare),
                onClick = { open = false; onCompare() },
                icon = GalleryIcons.SwapHoriz,
                enabled = canCompare,
                testTag = "saved-stack-compare",
            )
            GalleryMenuItem(
                text = stringResource(R.string.stacks_rename),
                onClick = { open = false; onRename() },
                icon = GalleryIcons.Rename,
                enabled = enabled,
                testTag = "saved-stack-rename",
            )
            GalleryMenuDivider()
            GalleryMenuItem(
                text = stringResource(R.string.stacks_unstack),
                onClick = { open = false; onUnstack() },
                icon = GalleryIcons.LinkOff,
                enabled = enabled,
                destructive = true,
                testTag = "saved-stack-unstack",
            )
        }
    }
}
