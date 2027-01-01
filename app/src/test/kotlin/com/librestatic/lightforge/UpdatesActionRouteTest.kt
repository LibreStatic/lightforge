package com.librestatic.lightforge

import com.librestatic.lightforge.core.data.GalleryActivityType
import com.librestatic.lightforge.feature.collections.UpdatesAction
import com.librestatic.lightforge.feature.collections.updatesActionFor
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdatesActionRouteTest {
    private val eventActions = mapOf(
        GalleryActivityType.Archived to UpdatesAction.OpenArchive,
        GalleryActivityType.Unarchived to UpdatesAction.OpenPhotos,
        GalleryActivityType.Trashed to UpdatesAction.OpenTrash,
        GalleryActivityType.Deleted to UpdatesAction.OpenTrash,
        GalleryActivityType.Restored to UpdatesAction.OpenPhotos,
        GalleryActivityType.Imported to UpdatesAction.OpenPhotos,
        GalleryActivityType.Exported to UpdatesAction.OpenPhotos,
        GalleryActivityType.AnalysisCompleted to UpdatesAction.OpenCleanup,
        GalleryActivityType.AnalysisFailed to UpdatesAction.OpenSettings,
    )

    private val actionRoutes = mapOf(
        UpdatesAction.OpenArchive to SurfaceRoute.Archive,
        UpdatesAction.OpenTrash to SurfaceRoute.Trash,
        UpdatesAction.OpenCleanup to SurfaceRoute.Cleanup,
        UpdatesAction.OpenSettings to SurfaceRoute.Settings,
        UpdatesAction.OpenPhotos to SurfaceRoute.Root,
    )

    @Test
    fun eventTypesMapToExpectedActions() {
        assertEquals(GalleryActivityType.entries.toSet(), eventActions.keys)
        eventActions.forEach { (type, expected) -> assertEquals(type.name, expected, updatesActionFor(type)) }
    }

    @Test
    fun actionsMapToExpectedRoutes() {
        assertEquals(UpdatesAction.entries.toSet(), actionRoutes.keys)
        actionRoutes.forEach { (action, expected) -> assertEquals(action.name, expected, updatesActionRoute(action)) }
    }

    @Test
    fun backReturnsToUpdatesOnlyForTheDestinationOpenedByAnEvent() {
        for (route in actionRoutes.values.filterNot { it == SurfaceRoute.Root }) {
            assertEquals(SurfaceRoute.Updates, updatesBackRoute(route, route))
            assertEquals(SurfaceRoute.Root, updatesBackRoute(route, null))
        }
        assertEquals(SurfaceRoute.Root, updatesBackRoute(SurfaceRoute.Settings, SurfaceRoute.Trash))
        assertEquals(SurfaceRoute.Root, updatesBackRoute(SurfaceRoute.Root, SurfaceRoute.Root))
    }
}
