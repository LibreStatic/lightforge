package com.librestatic.lightforge.feature.privatealbum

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
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsMenuItem

/**
 * The top bar actions of the open private album. The caller shows them only while the album is unlocked, so an
 * open menu goes away with them when it locks. The menu inherits the screenshot protection of the window.
 *
 * @param hasMedia the empty album has its own add button and no tiles to show details of.
 * @param onRecovery null until the album is protected, because the code needs its final key.
 * @param onProtectKeys null when the album is already protected by the screen lock.
 */
@Composable
internal fun PrivateAlbumActions(
    hasMedia: Boolean,
    onAdd: () -> Unit,
    onProtectKeys: (() -> Unit)?,
    onPortable: () -> Unit,
    onRecovery: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    if (hasMedia) {
        IconButton(onClick = onAdd, modifier = Modifier.testTag("private-add")) {
            Icon(GalleryIcons.Plus, contentDescription = stringResource(R.string.private_choose_media))
        }
    }
    if (onProtectKeys != null) {
        IconButton(onClick = onProtectKeys, modifier = Modifier.testTag("private-key-protection-open")) {
            Icon(GalleryIcons.Lock, contentDescription = stringResource(R.string.private_key_protection_action))
        }
    }
    Box {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("private-more")) {
            Icon(
                GalleryIcons.More,
                contentDescription = stringResource(
                    com.librestatic.lightforge.core.designsystem.R.string.gallery_selection_more,
                ),
            )
        }
        GalleryDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (onRecovery != null) GalleryMenuItem(
                text = stringResource(R.string.private_recovery_title),
                icon = GalleryIcons.Pin,
                onClick = { menuOpen = false; onRecovery() },
                testTag = "private-recovery-open-menu",
            )
            GalleryMenuItem(
                text = stringResource(R.string.private_portable_title),
                icon = GalleryIcons.Lock,
                onClick = { menuOpen = false; onPortable() },
                testTag = "private-portable-open",
            )
            if (hasMedia) MediaTileDetailsMenuItem(pictures = false, onDone = { menuOpen = false })
        }
    }
}
