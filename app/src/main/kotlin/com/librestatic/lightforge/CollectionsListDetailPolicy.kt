package com.librestatic.lightforge

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryNavigationType

/** Window thresholds for the Collections list-detail layout, in dp of the whole window (rail included). */
internal object CollectionsListDetailThresholds {
    /** An open list-detail stays until the window drops below this. */
    val MinWidth = 1100.dp

    /** From the single pane, the window has to clear this to switch, so a resize does not flap at the edge. */
    val EnterWidth = 1116.dp

    val ListPaneMin = 360.dp
    val ListPaneMax = 420.dp

    /** The list pane takes this share of the window before it is clamped. */
    const val ListPaneFraction = 0.3f
}

/**
 * Whether Collections, All albums and Device folders show their list beside the opened album.
 *
 * It is decided from the whole window width ([galleryAdaptiveLayoutInfo]'s input, not its
 * contentWidth): the 1100 dp threshold is a window class, and the rail only removes 80 dp from
 * either side of it. Only a rail layout qualifies; the floating navigation (compact windows, a
 * tabletop fold) always keeps single-pane navigation. Hysteresis for freely resized windows: from
 * [previous] = false the window needs 1116 dp, an open list-detail stays down to 1100 dp.
 */
internal fun collectionsListDetail(
    windowWidth: Dp,
    navigationType: GalleryNavigationType,
    previous: Boolean? = null,
): Boolean {
    if (navigationType != GalleryNavigationType.Rail) return false
    return if (previous == false) windowWidth >= CollectionsListDetailThresholds.EnterWidth
    else windowWidth >= CollectionsListDetailThresholds.MinWidth
}

/** Width of the list pane: a third of the window, never narrower than 360 dp nor wider than 420 dp. */
internal fun listPaneWidth(windowWidth: Dp): Dp =
    (windowWidth * CollectionsListDetailThresholds.ListPaneFraction)
        .coerceIn(CollectionsListDetailThresholds.ListPaneMin, CollectionsListDetailThresholds.ListPaneMax)

/** The surfaces that show a list of albums or folders and so host a detail pane in list-detail. */
internal fun collectionsListDetailSurface(route: SurfaceRoute, rootTab: RootTab): Boolean = when (route) {
    SurfaceRoute.AllAlbums, SurfaceRoute.DeviceFolders -> true
    SurfaceRoute.Root -> rootTab == RootTab.Collections
    else -> false
}

internal enum class CollectionsListDetailBack { ClearAlbum, Leave }

/** Back closes the album in the detail pane first; once the placeholder shows it behaves as usual. */
internal fun collectionsListDetailBack(
    listDetail: Boolean,
    route: SurfaceRoute,
    rootTab: RootTab,
    albumSelected: Boolean,
): CollectionsListDetailBack =
    if (listDetail && albumSelected && collectionsListDetailSurface(route, rootTab)) CollectionsListDetailBack.ClearAlbum
    else CollectionsListDetailBack.Leave

/** Where a resize sends the user: [route], the root tab to select (null keeps it), and the Album Back target. */
internal data class CollectionsListDetailMove(
    val route: SurfaceRoute,
    val rootTab: RootTab?,
    val albumReturnRoute: SurfaceRoute,
)

/**
 * Narrowing out of list-detail with an album in the pane keeps the user on that album, full width.
 * Back returns to the list that opened it, including All albums.
 */
internal fun collectionsListDetailNarrowMove(
    wasListDetail: Boolean?,
    listDetail: Boolean,
    route: SurfaceRoute,
    rootTab: RootTab,
    albumSelected: Boolean,
    returnRoute: SurfaceRoute,
): CollectionsListDetailMove? =
    if (wasListDetail == true && !listDetail && albumSelected && collectionsListDetailSurface(route, rootTab)) {
        CollectionsListDetailMove(SurfaceRoute.Album, null, returnRoute)
    } else null

/** False when the album was opened from Free up space, which has no pane to keep it in: it stays full width. */
internal fun hostsAlbumPane(albumReturnRoute: SurfaceRoute): Boolean = albumReturnRoute != SurfaceRoute.Cleanup

/**
 * Widening into list-detail while the single-pane Album route is open moves to the surface the album
 * was opened from, keeping it in the pane. Skipped while a media selection is active.
 */
internal fun collectionsListDetailWidenMove(
    wasListDetail: Boolean?,
    listDetail: Boolean,
    route: SurfaceRoute,
    albumSelected: Boolean,
    albumReturnRoute: SurfaceRoute,
    selectionActive: Boolean,
): CollectionsListDetailMove? =
    if (wasListDetail == false && listDetail && route == SurfaceRoute.Album && albumSelected && !selectionActive &&
        hostsAlbumPane(albumReturnRoute)
    ) {
        CollectionsListDetailMove(albumReturnRoute, RootTab.Collections.takeIf { albumReturnRoute == SurfaceRoute.Root }, albumReturnRoute)
    } else null

/**
 * True once an album without a pane was left for Free up space or a surface with a pane, so it must be
 * forgotten: list-detail would otherwise show it, though it was never opened there. The viewer and the
 * album's other child screens keep it.
 */
internal fun leftPanelessAlbum(route: SurfaceRoute, albumReturnRoute: SurfaceRoute, albumSelected: Boolean): Boolean =
    albumSelected && !hostsAlbumPane(albumReturnRoute) && when (route) {
        SurfaceRoute.Cleanup, SurfaceRoute.Root, SurfaceRoute.AllAlbums, SurfaceRoute.DeviceFolders -> true
        else -> false
    }

/** Private screens own their actions. The album list only has media actions with an open detail. */
internal fun albumSelectionControlsAllowed(route: SurfaceRoute, paneOpen: Boolean): Boolean = when (route) {
    SurfaceRoute.PrivateAlbum, SurfaceRoute.PrivateAlbumPicker -> false
    SurfaceRoute.AllAlbums -> paneOpen
    else -> true
}

/** The viewer can stay on the back stack while one of its child screens is visible. */
internal fun keepsAlbumForViewer(route: SurfaceRoute, fromAlbum: Boolean): Boolean =
    fromAlbum && when (route) {
        SurfaceRoute.Viewer, SurfaceRoute.PhotoEditor, SurfaceRoute.VideoEditor, SurfaceRoute.MotionPhoto -> true
        else -> false
    }
