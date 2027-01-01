package com.librestatic.lightforge

/**
 * Routes that paint their own full-bleed surface behind the system bars, so the scaffold gives
 * them no window insets at all.
 */
internal fun surfaceIsFullBleed(route: SurfaceRoute): Boolean = when (route) {
    SurfaceRoute.Viewer,
    SurfaceRoute.PhotoEditor,
    SurfaceRoute.VideoEditor,
    SurfaceRoute.PrivateAlbum,
    SurfaceRoute.PrivateAlbumPicker,
    // Its photos open in the same route, full screen; the other screens apply the insets themselves.
    SurfaceRoute.RemoteAlbums,
    -> true
    else -> false
}

/**
 * Routes that host their own top app bar inside the content, so the scaffold withholds the top
 * inset and lets that bar consume it.
 */
internal fun surfaceOwnsTopBar(route: SurfaceRoute): Boolean = when (route) {
    SurfaceRoute.PublicationRecoveries,
    SurfaceRoute.Settings,
    SurfaceRoute.About,
    SurfaceRoute.People,
    SurfaceRoute.Moment,
    SurfaceRoute.ManualMoment,
    SurfaceRoute.MemoryVideo,
    SurfaceRoute.MomentEdit,
    SurfaceRoute.MotionPhoto,
    SurfaceRoute.CreationGif,
    SurfaceRoute.Collage,
    SurfaceRoute.MemoriesBrowser,
    SurfaceRoute.AllAlbums,
    SurfaceRoute.PdfStudio,
    -> true
    else -> false
}

/**
 * Controls are drawn above the route's content, before any top bar the route owns, so whenever the
 * scaffold withholds the top inset the control has to apply it itself or it paints over the status
 * bar. True for both full-bleed routes and routes that own their top bar.
 */
internal fun surfaceControlsNeedTopInset(route: SurfaceRoute): Boolean =
    surfaceIsFullBleed(route) || surfaceOwnsTopBar(route)

/**
 * Viewers, editors, creation flows and the private album take the whole window: no navigation panel
 * and no player bar.
 */
internal fun surfaceIsFocalTask(route: SurfaceRoute): Boolean = when (route) {
    SurfaceRoute.Viewer,
    SurfaceRoute.PhotoEditor,
    SurfaceRoute.VideoEditor,
    SurfaceRoute.MotionPhoto,
    SurfaceRoute.ManualMoment,
    SurfaceRoute.MemoryVideo,
    SurfaceRoute.CreationGif,
    SurfaceRoute.Collage,
    SurfaceRoute.Moment,
    SurfaceRoute.MomentEdit,
    SurfaceRoute.PrivateAlbum,
    SurfaceRoute.PrivateAlbumPicker,
    -> true
    else -> false
}

/** The section the panel marks: results opened from a Collections tile still belong to Collections. */
internal fun markedSection(tab: RootTab, searchFromCollections: Boolean): RootTab =
    if (tab == RootTab.Search && searchFromCollections) RootTab.Collections else tab

/** Where Back leads from a section other than Photos. */
internal fun rootBackTarget(tab: RootTab, searchFromCollections: Boolean): RootTab =
    if (markedSection(tab, searchFromCollections) != tab) RootTab.Collections else RootTab.Photos

/**
 * Routes that keep the floating navigation panel: Photos, Collections, Search and every list opened
 * from them, on the device or on a server. Forms and setup flows go without it, as their switches
 * and buttons sit where the panel would. Screens inside these that need the whole window hide it
 * themselves with HideNavigationPanel.
 */
internal fun surfaceShowsNavigationPanel(route: SurfaceRoute): Boolean = !surfaceIsFocalTask(route) && when (route) {
    SurfaceRoute.Settings,
    SurfaceRoute.About,
    SurfaceRoute.LocalBackup,
    SurfaceRoute.LocalBackupTasks,
    SurfaceRoute.RemoteBackup,
    SurfaceRoute.OwnSync,
    SurfaceRoute.LocalSharing,
    SurfaceRoute.PublicationRecoveries,
    SurfaceRoute.Import,
    SurfaceRoute.PdfStudio,
    -> false
    else -> true
}
