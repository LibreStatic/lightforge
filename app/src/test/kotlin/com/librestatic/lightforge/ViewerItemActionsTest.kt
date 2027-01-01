package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.RemoteVolume
import com.librestatic.lightforge.core.model.ServerVolume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerItemActionsTest {
    private val nothing = {}

    /** Every action there is, as a source could offer them by mistake. */
    private val all = ViewerItemActions(
        onToggleFavorite = nothing, onShare = nothing, onShareSanitized = nothing, onEdit = nothing, onRename = nothing,
        onCopy = nothing, onMove = nothing, onOpenWith = nothing, onSetAs = nothing, onPrint = nothing, onRepairDate = nothing,
        onEditLocation = nothing, onTrash = nothing, trashLabel = "Trash", onDelete = nothing, onArchive = nothing,
        archiveLabel = "Archive", onMoveToPrivate = nothing, onMotionPhoto = nothing, onSlideshow = nothing, onCast = nothing,
        onSaveFrame = {}, onAddSubtitleFile = nothing, onSearchText = {},
    )

    @Test
    fun aServerPhotoCanBeAFavouriteAndArchivedButNothingElseIsAskedOfAndroid() {
        for (volume in listOf(RemoteVolume, ServerVolume, "server:nas", "audio:external_primary", "cloud")) {
            val offered = all.copy(isFavorite = true).allowedFor(MediaKey(volume, 7))
            assertTrue(offered.isFavorite)
            assertNotNull(offered.onToggleFavorite)
            assertNotNull(offered.onArchive)
            assertEquals("Archive", offered.archiveLabel)
            assertNull(offered.onTrash)
            assertNull(offered.trashLabel)
            assertNull(offered.onMoveToPrivate)
            assertNull(offered.onMove)
            assertNull(offered.onRepairDate)
            assertNull(offered.onEditLocation)
            assertNull(offered.stack)
        }
    }

    /** The number of a photo of a server can be the one of another photo on the device. */
    @Test
    fun favouriteAndArchiveOfAServerPhotoNeverReachTheOneOfTheDeviceWithItsNumber() {
        fun home(key: MediaKey) = key.byHome(server = { "server $it" }, device = { "device ${it.volumeName} ${it.mediaStoreId}" })

        assertEquals("server 7", home(MediaKey(ServerVolume, 7)))
        assertEquals("server 7", home(MediaKey(RemoteVolume, 7)))
        assertEquals("device external_primary 7", home(MediaKey("external_primary", 7)))
    }

    @Test
    fun whatIsAskedOfAndroidNeverNamesAServerPhoto() {
        val device = MediaActionTarget(MediaKey("external_primary", 7), MediaKind.Image)
        val asked = listOf(device, MediaActionTarget(MediaKey(ServerVolume, 7), MediaKind.Image), MediaActionTarget(MediaKey(RemoteVolume, 7), MediaKind.Video)) +
            listOf("server:nas", "cloud").map { MediaActionTarget(MediaKey(it, 7), MediaKind.Image) }

        assertEquals(listOf(device), asked.onThisDevice())
    }

    @Test
    fun theRestStaysForAServerPhoto() {
        val offered = all.allowedFor(MediaKey(RemoteVolume, 7))
        listOf(
            offered.onShare, offered.onEdit, offered.onRename, offered.onCopy, offered.onDelete, offered.onMotionPhoto,
            offered.onSlideshow, offered.onCast, offered.onSaveFrame, offered.onAddSubtitleFile,
        ).forEach(::assertNotNull)
    }

    @Test
    fun aPhotoOfTheDeviceKeepsEverything() {
        assertSame(all, all.allowedFor(MediaKey("external_primary", 7)))
        assertEquals(all, all.allowedFor(null))
    }
}
