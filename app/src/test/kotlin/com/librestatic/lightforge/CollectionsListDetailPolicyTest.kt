package com.librestatic.lightforge

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryNavigationType
import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionsListDetailPolicyTest {
    private val rail = GalleryNavigationType.Rail
    private val floating = GalleryNavigationType.Floating

    @Test
    fun `wide rail windows use list detail`() {
        assertEquals(true, collectionsListDetail(1280.dp, rail))
        assertEquals(true, collectionsListDetail(1100.dp, rail))
        assertEquals(false, collectionsListDetail(1099.dp, rail))
        assertEquals(false, collectionsListDetail(840.dp, rail))
    }

    @Test
    fun `floating navigation never uses list detail`() {
        assertEquals(false, collectionsListDetail(1400.dp, floating))
        assertEquals(false, collectionsListDetail(1400.dp, floating, previous = true))
    }

    @Test
    fun `entering needs the hysteresis margin and staying does not`() {
        assertEquals(false, collectionsListDetail(1110.dp, rail, previous = false))
        assertEquals(true, collectionsListDetail(1116.dp, rail, previous = false))
        assertEquals(true, collectionsListDetail(1105.dp, rail, previous = true))
        assertEquals(true, collectionsListDetail(1105.dp, rail, previous = null))
        assertEquals(false, collectionsListDetail(1099.dp, rail, previous = true))
    }

    @Test
    fun `list pane width is clamped`() {
        assertEquals(360.dp, listPaneWidth(1100.dp))
        assertEquals(384.dp, listPaneWidth(1280.dp))
        assertEquals(420.dp, listPaneWidth(1920.dp))
        assertEquals(420.dp, listPaneWidth(3000.dp))
    }

    @Test
    fun `only the list surfaces host a detail pane`() {
        assertEquals(true, collectionsListDetailSurface(SurfaceRoute.Root, RootTab.Collections))
        assertEquals(true, collectionsListDetailSurface(SurfaceRoute.AllAlbums, RootTab.Photos))
        assertEquals(true, collectionsListDetailSurface(SurfaceRoute.DeviceFolders, RootTab.Photos))
        assertEquals(false, collectionsListDetailSurface(SurfaceRoute.Root, RootTab.Photos))
        assertEquals(false, collectionsListDetailSurface(SurfaceRoute.Root, RootTab.Search))
        assertEquals(false, collectionsListDetailSurface(SurfaceRoute.Album, RootTab.Collections))
    }

    @Test
    fun `back clears the album before leaving`() {
        assertEquals(
            CollectionsListDetailBack.ClearAlbum,
            collectionsListDetailBack(true, SurfaceRoute.Root, RootTab.Collections, albumSelected = true),
        )
        assertEquals(
            CollectionsListDetailBack.Leave,
            collectionsListDetailBack(true, SurfaceRoute.Root, RootTab.Collections, albumSelected = false),
        )
        assertEquals(
            CollectionsListDetailBack.Leave,
            collectionsListDetailBack(false, SurfaceRoute.AllAlbums, RootTab.Photos, albumSelected = true),
        )
        assertEquals(
            CollectionsListDetailBack.Leave,
            collectionsListDetailBack(true, SurfaceRoute.Root, RootTab.Photos, albumSelected = true),
        )
        assertEquals(
            CollectionsListDetailBack.Leave,
            collectionsListDetailBack(true, SurfaceRoute.Album, RootTab.Collections, albumSelected = true),
        )
    }
}
