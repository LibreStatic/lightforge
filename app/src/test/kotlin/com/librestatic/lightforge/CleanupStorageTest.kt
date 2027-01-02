package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.StorageCategoryRow
import com.librestatic.lightforge.core.database.StorageFolderRow
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.feature.collections.StorageFolderUi
import com.librestatic.lightforge.feature.collections.StorageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CleanupStorageTest {
    @Test
    fun segmentsFollowTheChartOrderAndSkipEmptyCategories() {
        val ui = storageBreakdownUi(
            rows = listOf(
                StorageCategoryRow("Trash", 1, 5),
                StorageCategoryRow("Videos", 2, 100),
                StorageCategoryRow("Photos", 3, 10),
                StorageCategoryRow("Raw", 0, 0),
            ),
            folders = listOf(StorageFolderRow("external_primary", "DCIM/Camera/", 1, "Camera", 110, 5)),
            device = 1_000L to 400L,
        )
        assertEquals(listOf(StorageKind.Photos, StorageKind.Videos, StorageKind.Trash), ui.segments.map { it.kind })
        assertEquals(115L, ui.libraryBytes)
        assertEquals(1_000L, ui.deviceTotalBytes)
        assertEquals(400L, ui.deviceUsedBytes)
    }

    @Test
    fun noDeviceAnswerHidesTheDeviceLine() {
        val ui = storageBreakdownUi(emptyList(), emptyList(), null)
        assertNull(ui.deviceTotalBytes)
        assertNull(ui.deviceUsedBytes)
    }

    @Test
    fun folderRowOpensItsPhysicalAlbum() {
        val album = storageFolderAlbum(StorageFolderUi("external_primary", "DCIM/Camera/", 42, "Camera", 10, 3))
        assertEquals(AlbumKey.Physical("external_primary", 42), album?.key)
        assertNull(storageFolderAlbum(StorageFolderUi("external_primary", "X/", null, "X", 10, 3)))
    }

    @Test
    fun albumIsNamedLikeItsRowWhenTheBucketNameIsMissing() {
        listOf(null, " ").forEach { bucketName ->
            val album = storageFolderAlbum(StorageFolderUi("external_primary", "DCIM/Camera/", 42, bucketName, 10, 3))
            assertEquals("Camera", album?.name)
        }
    }
}
