package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource

/**
 * The three-dot menu of a screen whose only extra option is the detailed view. A screen that already has a menu
 * puts [MediaTileDetailsMenuItem] in it instead. Hidden where the choice cannot be changed, so it is never empty.
 */
@Composable
fun MediaTileDetailsOverflow(modifier: Modifier = Modifier) {
    if (LocalMediaTileDetailsChange.current == null) return
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        GalleryExpressiveIconButton(onClick = { expanded = true }, modifier = Modifier.testTag("grid-more")) {
            Icon(GalleryIcons.More, contentDescription = stringResource(R.string.gallery_selection_more))
        }
        GalleryDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MediaTileDetailsMenuItem(onDone = { expanded = false })
        }
    }
}
