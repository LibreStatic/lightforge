package com.librestatic.lightforge

import androidx.compose.runtime.Composable
import com.librestatic.lightforge.core.data.GalleryActivityEvent
import com.librestatic.lightforge.feature.collections.UpdatesAction
import com.librestatic.lightforge.feature.collections.UpdatesContent

/** The surface an Updates row's action opens; [UpdatesAction.OpenPhotos] also switches to the Photos tab. */
internal fun updatesActionRoute(action: UpdatesAction): SurfaceRoute = when (action) {
    UpdatesAction.OpenArchive -> SurfaceRoute.Archive
    UpdatesAction.OpenTrash -> SurfaceRoute.Trash
    UpdatesAction.OpenCleanup -> SurfaceRoute.Cleanup
    UpdatesAction.OpenSettings -> SurfaceRoute.Settings
    UpdatesAction.OpenPhotos -> SurfaceRoute.Root
}

/** Back returns to the event list only for a destination opened from that list. */
internal fun updatesBackRoute(current: SurfaceRoute, openedFromUpdates: SurfaceRoute?): SurfaceRoute =
    if (current == openedFromUpdates && current != SurfaceRoute.Root) SurfaceRoute.Updates else SurfaceRoute.Root

/** Updates with its navigation wired; kept out of ProductionGalleryApp, whose method is near the JVM size limit. */
@Composable
internal fun UpdatesRoute(
    events: List<GalleryActivityEvent>,
    showTitle: Boolean,
    interruptedSaves: Int,
    onNavigate: (route: SurfaceRoute, toPhotosTab: Boolean) -> Unit,
) {
    UpdatesContent(
        events,
        showTitle = showTitle,
        interruptedSaves = interruptedSaves,
        onOpenInterruptedSaves = { onNavigate(SurfaceRoute.PublicationRecoveries, false) },
        onEventAction = { action -> onNavigate(updatesActionRoute(action), action == UpdatesAction.OpenPhotos) },
    )
}
