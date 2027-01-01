package com.librestatic.lightforge

import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.model.DeviceVolumes
import com.librestatic.lightforge.core.model.audioKey
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.RemoteVolume
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.mediastore.MediaAction
import com.librestatic.lightforge.core.mediastore.MediaActionPhase
import com.librestatic.lightforge.core.mediastore.MediaActionReducer
import com.librestatic.lightforge.core.selection.SelectionSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trash, delete, move, dates, places and albums all take the files of a selection from here. */
class DeviceTargetsTest {
    private val device = MediaKey("external_primary", 7)

    @Test fun aServerPhotoNeverBecomesAFileThatAndroidActsOn() {
        val targets = DeviceTargets()
        targets[device] = MediaActionTarget(device, MediaKind.Image)
        for (volume in listOf(ServerVolume, RemoteVolume)) {
            val server = MediaKey(volume, 7)
            targets[server] = MediaActionTarget(server, MediaKind.Image)
            targets[server] = MediaActionTarget(device, MediaKind.Image)
            targets[device] = MediaActionTarget(server, MediaKind.Image)
            assertNull(targets[server])
            targets.remove(server)
        }
        assertEquals(listOf(device), targets.values.map { it.key })
        targets.clear()
        assertTrue(targets.values.isEmpty())
    }

    @Test fun theFilesOfASelectionLeaveTheOnesOfServersOut() {
        assertEquals(listOf(device), setOf(MediaKey(ServerVolume, 7), device, MediaKey(RemoteVolume, 7)).keysOnThisDevice())
    }

    /** With the photos of servers picked in between, some with the number of one that is here. */
    @Test fun trashAsksAndroidForExactlyTheItemsOfTheDevice() {
        val other = MediaKey("external_primary", 9)
        val targets = DeviceTargets()
        val picked = listOf(MediaKey(ServerVolume, 7), device, MediaKey(RemoteVolume, 9), other, MediaKey(ServerVolume, 8))
        picked.forEach { targets[it] = MediaActionTarget(it, MediaKind.Image) }
        val selected = SelectionSpec.explicit(picked)

        assertEquals(SelectionPlaces(onDevice = 2, onServers = 3), selected.places(5))
        val request = targets.requestFor(selected)
        assertEquals(listOf(device, other), request!!.map { it.key })
        val staged = MediaActionReducer.stage(MediaActionReducer.start(MediaAction.Trash(true), request.size.toLong()), request)
        assertEquals(listOf(device, other), (staged.phase as MediaActionPhase.AwaitingSystem).targets.map { it.key })
        assertEquals(picked - listOf(device, other).toSet(), selected.onServersOnly().keys.toList())
    }

    @Test fun aSelectionWithOnlyServerItemsAsksAndroidNothing() {
        val targets = DeviceTargets()
        val picked = listOf(MediaKey(ServerVolume, 7), MediaKey(RemoteVolume, 7))
        picked.forEach { targets[it] = MediaActionTarget(it, MediaKind.Image) }
        val selected = SelectionSpec.explicit(picked)

        assertNull(targets.requestFor(selected))
        assertEquals(SelectionPlaces(onDevice = 0, onServers = 2), selected.places(2))
    }

    /** Two of the device, a photo and an audio file, among everything that is not, all with numbers that are here too. */
    @Test fun onlyWhatIsKnownToBeOfTheDeviceReachesARequest() {
        val photo = MediaKey("external_primary", 1)
        val audio = MediaKey("1234-abcd", 2)
        val picked = listOf(
            MediaKey(ServerVolume, 1), photo, MediaKey("server:nas", 1), MediaKey("cloud", 1), audio,
            MediaKey(RemoteVolume, 2), audioKey("server:nas", 2), audioKey("external_primary", 1),
        )
        DeviceVolumes.install { setOf("external_primary", "1234-abcd") }
        try {
            val targets = DeviceTargets()
            picked.forEach { targets[it] = MediaActionTarget(it, MediaKind.Image) }
            val selected = SelectionSpec.explicit(picked)
            val request = targets.requestFor(selected)!!
            val actions = listOf(
                MediaAction.Trash(true), MediaAction.Delete, MediaAction.Write, MediaAction.Favorite(true),
            )
            for (action in actions) {
                val staged = MediaActionReducer.stage(MediaActionReducer.start(action, request.size.toLong()), request)
                val asked = (staged.phase as MediaActionPhase.AwaitingSystem).targets.map { it.key }
                assertEquals("$action", listOf(photo, audio), asked)
            }
            // The viewer, dates, places and every other system request; then moves; then the private album.
            assertEquals(listOf(photo, audio), picked.map { MediaActionTarget(it, MediaKind.Image) }.onThisDevice().map { it.key })
            assertEquals(listOf(photo, audio), picked.keysOnThisDevice())
            val shown = picked.map { TimelineMedia(it, MediaKind.Image, 1, 1, 1, 1, 0) }
            assertEquals(listOf(photo, audio), shown.itemsOnThisDevice().map { it.key })
            assertEquals(SelectionPlaces(onDevice = 2, onServers = 6), selected.places(8))
            assertEquals(picked - setOf(photo, audio), selected.onServersOnly().keys.toList())
        } finally {
            DeviceVolumes.install(null)
        }
    }

    @Test fun aCardThatIsNotHereOrAnAndroidThatDoesNotAnswerIsRefused() {
        val card = MediaKey("1234-abcd", 2)
        try {
            assertTrue(listOf(card).keysOnThisDevice().isEmpty())
            DeviceVolumes.install { setOf("external_primary") }
            assertTrue(listOf(card).keysOnThisDevice().isEmpty())
            DeviceVolumes.install { error("no answer") }
            assertEquals(listOf(device), listOf(card, device).keysOnThisDevice())
        } finally {
            DeviceVolumes.install(null)
        }
    }

    @Test fun everythingInPhotosIsCountedByPlaceAndOnlyTheServersStaySelected() {
        val all = SelectionSpec.everywhere(SelectionSpec.queryAll(MediaQuery()), listOf(MediaKey(ServerVolume, 2)))
        assertEquals(SelectionPlaces(onDevice = 10, onServers = 3), all.places(13, onServers = 3))
        assertEquals(SelectionPlaces(onDevice = 0, onServers = 3), all.places(3, onServers = 3))
        val shown = listOf(MediaKey(ServerVolume, 1), MediaKey(ServerVolume, 2), device)
        assertEquals(listOf(MediaKey(ServerVolume, 1)), all.onServersOnly(shown).keys.toList())
    }
}
