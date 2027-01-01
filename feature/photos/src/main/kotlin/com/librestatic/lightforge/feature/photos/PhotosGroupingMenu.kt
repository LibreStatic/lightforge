package com.librestatic.lightforge.feature.photos

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.designsystem.GalleryDropdownMenu
import com.librestatic.lightforge.core.designsystem.GalleryMenuIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuItem

/** The "Group by" entry for the overflow menu of a screen that shows the Photos timeline over other photos. */
@Composable
fun PhotosGroupingMenuItem(onClick: () -> Unit) =
    GalleryMenuItem(
        text = stringResource(R.string.photos_menu_group),
        icon = GalleryMenuIcons.GroupBy,
        onClick = onClick,
        testTag = "photos_group",
    )

@Composable
fun PhotosGroupingMenu(
    expanded: Boolean,
    grouping: PhotosGrouping,
    onDismiss: () -> Unit,
    onGroupingChange: (PhotosGrouping) -> Unit,
) {
    GalleryDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        PhotosGrouping.entries.forEach { option ->
            GalleryMenuItem(
                text = stringResource(option.labelRes),
                icon = option.icon,
                checked = option == grouping,
                radio = true,
                checkedDescription = stringResource(R.string.photos_menu_checked),
                onClick = {
                    onDismiss()
                    onGroupingChange(option)
                },
                testTag = "photos_group_${option.name.lowercase()}",
            )
        }
    }
}
