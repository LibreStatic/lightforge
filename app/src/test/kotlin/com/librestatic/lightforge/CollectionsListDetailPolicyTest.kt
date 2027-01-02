package com.librestatic.lightforge

import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryNavigationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `narrowing keeps the album full width and Back goes to its list`() {
        assertEquals(
            CollectionsListDetailMove(SurfaceRoute.Album, null, SurfaceRoute.DeviceFolders),
            collectionsListDetailNarrowMove(true, false, SurfaceRoute.DeviceFolders, RootTab.Photos, true, SurfaceRoute.DeviceFolders),
        )
        assertEquals(
            CollectionsListDetailMove(SurfaceRoute.Album, null, SurfaceRoute.AllAlbums),
            collectionsListDetailNarrowMove(true, false, SurfaceRoute.AllAlbums, RootTab.Collections, true, SurfaceRoute.AllAlbums),
        )
        assertEquals(null, collectionsListDetailNarrowMove(true, false, SurfaceRoute.Root, RootTab.Collections, false, SurfaceRoute.Root))
        assertEquals(null, collectionsListDetailNarrowMove(true, false, SurfaceRoute.Album, RootTab.Collections, true, SurfaceRoute.Root))
        assertEquals(null, collectionsListDetailNarrowMove(true, true, SurfaceRoute.Root, RootTab.Collections, true, SurfaceRoute.Root))
        assertEquals(null, collectionsListDetailNarrowMove(null, false, SurfaceRoute.Root, RootTab.Collections, true, SurfaceRoute.Root))
    }

    @Test
    fun `an album opened from Free up space never moves into a pane`() {
        assertNull(collectionsListDetailWidenMove(false, true, SurfaceRoute.Album, true, SurfaceRoute.Cleanup, false))
        assertFalse(hostsAlbumPane(SurfaceRoute.Cleanup))
        assertTrue(hostsAlbumPane(SurfaceRoute.Root))
    }

    @Test
    fun `an album without a pane is forgotten once left`() {
        listOf(SurfaceRoute.Cleanup, SurfaceRoute.Root, SurfaceRoute.AllAlbums, SurfaceRoute.DeviceFolders).forEach {
            assertTrue(leftPanelessAlbum(it, SurfaceRoute.Cleanup, true))
        }
        listOf(SurfaceRoute.Album, SurfaceRoute.Viewer, SurfaceRoute.PhotoEditor).forEach {
            assertFalse(leftPanelessAlbum(it, SurfaceRoute.Cleanup, true))
        }
        assertFalse(leftPanelessAlbum(SurfaceRoute.Root, SurfaceRoute.Root, true))
        assertFalse(leftPanelessAlbum(SurfaceRoute.Cleanup, SurfaceRoute.Cleanup, false))
    }

    @Test
    fun `widening on the Album route moves to the surface it came from`() {
        assertEquals(
            CollectionsListDetailMove(SurfaceRoute.Root, RootTab.Collections, SurfaceRoute.Root),
            collectionsListDetailWidenMove(false, true, SurfaceRoute.Album, true, SurfaceRoute.Root, false),
        )
        assertEquals(
            CollectionsListDetailMove(SurfaceRoute.DeviceFolders, null, SurfaceRoute.DeviceFolders),
            collectionsListDetailWidenMove(false, true, SurfaceRoute.Album, true, SurfaceRoute.DeviceFolders, false),
        )
        assertEquals(
            CollectionsListDetailMove(SurfaceRoute.AllAlbums, null, SurfaceRoute.AllAlbums),
            collectionsListDetailWidenMove(false, true, SurfaceRoute.Album, true, SurfaceRoute.AllAlbums, false),
        )
        assertEquals(null, collectionsListDetailWidenMove(false, true, SurfaceRoute.Album, true, SurfaceRoute.Root, true))
        assertEquals(null, collectionsListDetailWidenMove(false, true, SurfaceRoute.Album, false, SurfaceRoute.Root, false))
        assertEquals(null, collectionsListDetailWidenMove(false, true, SurfaceRoute.Root, true, SurfaceRoute.Root, false))
        assertEquals(null, collectionsListDetailWidenMove(null, true, SurfaceRoute.Album, true, SurfaceRoute.Root, false))
        assertEquals(null, collectionsListDetailWidenMove(false, false, SurfaceRoute.Album, true, SurfaceRoute.Root, false))
    }

    @Test
    fun `album selection actions never follow the user into private screens`() {
        for (open in listOf(false, true)) {
            assertEquals(false, albumSelectionControlsAllowed(SurfaceRoute.PrivateAlbum, open))
            assertEquals(false, albumSelectionControlsAllowed(SurfaceRoute.PrivateAlbumPicker, open))
            assertEquals(open, albumSelectionControlsAllowed(SurfaceRoute.AllAlbums, open))
        }
    }

    @Test
    fun `viewer children retain only albums belonging to that viewer`() {
        for (route in listOf(SurfaceRoute.Viewer, SurfaceRoute.PhotoEditor, SurfaceRoute.VideoEditor, SurfaceRoute.MotionPhoto)) {
            assertEquals(true, keepsAlbumForViewer(route, fromAlbum = true))
            assertEquals(false, keepsAlbumForViewer(route, fromAlbum = false))
        }
        assertEquals(false, keepsAlbumForViewer(SurfaceRoute.Root, fromAlbum = true))
    }

    @Test
    fun `explorer select all releases album selection before selecting folders or files`() {
        val actions = mutableListOf("album")
        val access = MediaSelectionAccess(
            selecting = false,
            isSelected = { false },
            toggle = {},
            beforeExplorerSelection = { actions.clear() },
            selectAll = { actions += "files" },
        )
        access.selectAllInExplorer { actions += "folders" }
        assertEquals(listOf("folders", "files"), actions)
    }
}
