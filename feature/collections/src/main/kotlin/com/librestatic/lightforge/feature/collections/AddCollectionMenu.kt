package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem

/** What can be added to Collections, next to its title. An entry without an action is left out. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AddCollectionMenu(onCreateAlbum: () -> Unit, onAddFromServer: (() -> Unit)?, onNewFolder: (() -> Unit)?) {
    var expanded by remember { mutableStateOf(false) }
    fun choose(action: () -> Unit) {
        expanded = false
        action()
    }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("collections-add"),
        ) {
            Icon(GalleryIcons.Plus, contentDescription = stringResource(R.string.collections_add))
        }
        GalleryDropdownMenu(expanded, { expanded = false }) {
            GalleryMenuItem(stringResource(R.string.collections_create_album), { choose(onCreateAlbum) },
                icon = GalleryIcons.Album, testTag = "collections-add-album")
            if (onAddFromServer != null) GalleryMenuItem(stringResource(R.string.collections_add_from_server), { choose(onAddFromServer) },
                icon = GalleryIcons.Server, testTag = "collections-add-from-server")
            if (onNewFolder != null) GalleryMenuItem(stringResource(R.string.collections_add_folder), { choose(onNewFolder) },
                icon = GalleryIcons.CreateNewFolder, testTag = "collections-add-folder")
        }
    }
}
