package com.librestatic.lightforge

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.librestatic.lightforge.core.designsystem.LocalGalleryTopBarWindowInsets
import com.librestatic.lightforge.core.model.AlbumAvailability
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.feature.collections.CollectionsAlbumDetailPane
import com.librestatic.lightforge.feature.collections.CollectionsListDetailDividerWidth
import com.librestatic.lightforge.feature.collections.CollectionsListDetailLayout

/**
 * Collections, All albums and Device folders on very wide windows: [list] stays on the left and the
 * opened [album] fills the pane beside it, under a bar of its own without a back arrow (Back
 * closes the album instead). Kept out of ProductionGalleryApp, whose method is near the JVM size limit.
 *
 * [detailAppliesTopInset] is true when the shell has not applied the status bar inset above this
 * pane (All albums draws its own bar), so the detail bar has to.
 */
@Composable
internal fun CollectionsListDetailRoute(
    windowWidth: Dp?,
    album: AlbumSummary?,
    detailAppliesTopInset: Boolean,
    list: @Composable () -> Unit,
    detail: @Composable (AlbumSummary) -> Unit,
) {
    CollectionsListDetailLayout(
        listWidth = windowWidth?.let(::listPaneWidth),
        list = list,
        detail = album?.let { open ->
            {
                CompositionLocalProvider(
                    LocalGalleryTopBarWindowInsets provides if (detailAppliesTopInset) null else WindowInsets(0, 0, 0, 0),
                ) {
                    CollectionsAlbumDetailPane(
                        title = open.name ?: stringResource(com.librestatic.lightforge.feature.album.R.string.album_untitled),
                        subtitle = open.takeIf { it.availability != AlbumAvailability.VolumeUnavailable }?.let {
                            pluralStringResource(
                                com.librestatic.lightforge.feature.album.R.plurals.album_item_count,
                                it.itemCount.toInt(),
                                it.itemCount,
                            )
                        },
                    ) { detail(open) }
                }
            }
        },
    )
}

/** Start inset of the shell's bottom controls (the selection bar) so they sit over the detail pane only. */
internal fun collectionsListDetailControlsInset(windowWidth: Dp): Dp =
    listPaneWidth(windowWidth) + CollectionsListDetailDividerWidth
