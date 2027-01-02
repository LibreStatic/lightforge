package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar

/** Thickness of the divider between the panes of [CollectionsListDetailLayout]. */
val CollectionsListDetailDividerWidth: Dp = 1.dp

/**
 * Two panes side by side: [list] in a pane [listWidth] wide, a divider, and [detail] filling the
 * rest. [detail] is null while nothing is selected, which shows the placeholder. Presentational:
 * the pane widths and when to use this are decided by the app.
 */
@Composable
fun CollectionsListDetailLayout(
    listWidth: Dp?,
    list: @Composable () -> Unit,
    detail: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxSize()) {
        // Keep the list at the same composition location when a resize adds or removes the pane.
        Box(if (listWidth == null) Modifier.fillMaxSize() else Modifier.width(listWidth).fillMaxHeight()) { list() }
        if (listWidth == null) return@Row
        VerticalDivider(thickness = CollectionsListDetailDividerWidth)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (detail != null) detail() else CollectionsDetailPlaceholder()
        }
    }
}

/** Shown in the detail pane until an album or folder is picked from the list. */
@Composable
fun CollectionsDetailPlaceholder(modifier: Modifier = Modifier) {
    GalleryEmptyState(
        title = stringResource(R.string.collections_detail_placeholder_title),
        body = stringResource(R.string.collections_detail_placeholder_hint),
        icon = GalleryIcons.PhotoLibrary,
        modifier = modifier.fillMaxSize(),
    )
}

/** The detail pane's own bar (title and count, no back arrow: Back closes the album) over [content]. */
@Composable
fun CollectionsAlbumDetailPane(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        GalleryTopAppBar(title = title, subtitle = subtitle)
        Box(Modifier.weight(1f)) { content() }
    }
}
