package com.librestatic.lightforge

import org.junit.Assert.assertEquals
import org.junit.Test

class SurfaceNavigationPanelPolicyTest {

    @Test
    fun `library and server lists keep the panel`() {
        listOf(
            SurfaceRoute.Root, SurfaceRoute.Updates, SurfaceRoute.Album, SurfaceRoute.AllAlbums,
            SurfaceRoute.DeviceFolders, SurfaceRoute.RemoteAlbums, SurfaceRoute.MemoriesBrowser,
            SurfaceRoute.People, SurfaceRoute.Cleanup, SurfaceRoute.SmartAlbums, SurfaceRoute.Documents,
            SurfaceRoute.Stacks, SurfaceRoute.Trash, SurfaceRoute.Archive, SurfaceRoute.HighlightCollection,
            SurfaceRoute.OfflinePlaces,
        ).forEach { assertEquals(it.name, true, surfaceShowsNavigationPanel(it)) }
    }

    @Test
    fun `focal tasks and setup screens take the whole window`() {
        listOf(
            SurfaceRoute.Viewer, SurfaceRoute.PhotoEditor, SurfaceRoute.VideoEditor,
            SurfaceRoute.MotionPhoto, SurfaceRoute.CreationGif, SurfaceRoute.Collage,
            SurfaceRoute.ManualMoment, SurfaceRoute.MemoryVideo, SurfaceRoute.Moment,
            SurfaceRoute.PrivateAlbum, SurfaceRoute.PrivateAlbumPicker, SurfaceRoute.Settings,
            SurfaceRoute.LocalBackup, SurfaceRoute.RemoteBackup, SurfaceRoute.OwnSync,
            SurfaceRoute.Import, SurfaceRoute.PdfStudio,
        ).forEach { assertEquals(it.name, false, surfaceShowsNavigationPanel(it)) }
    }

    @Test
    fun resultsOpenedFromCollectionsStayInCollections() {
        assertEquals(RootTab.Collections, markedSection(RootTab.Search, searchFromCollections = true))
        assertEquals(RootTab.Collections, rootBackTarget(RootTab.Search, searchFromCollections = true))
        assertEquals(RootTab.Search, markedSection(RootTab.Search, searchFromCollections = false))
        assertEquals(RootTab.Photos, rootBackTarget(RootTab.Search, searchFromCollections = false))
        assertEquals(RootTab.Photos, rootBackTarget(RootTab.Collections, searchFromCollections = false))
    }
}
