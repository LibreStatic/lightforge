package com.librestatic.lightforge.core.mediastore

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.librestatic.lightforge.core.model.DeviceVolumes
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.RemoteVolume
import com.librestatic.lightforge.core.model.ServerVolume
import com.librestatic.lightforge.core.model.audioKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The last check before Android is asked, for whatever way the items got here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MediaStoreActionCoordinatorTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val asked = mutableListOf<List<Uri>>()
    private val photo = MediaKey("external_primary", 1)
    private val onCard = MediaKey("1234-abcd", 2)
    private val foreign = listOf(
        MediaKey(ServerVolume, 3), MediaKey(RemoteVolume, 3), MediaKey("server:nas", 3), audioKey("external_primary", 3),
        MediaKey("cloud", 3),
    )

    @Before fun connectACard() = DeviceVolumes.install { setOf("external_primary", "1234-abcd") }
    @After fun takeItOut() = DeviceVolumes.install(null)

    private fun coordinator(action: MediaAction, count: Int) = MediaStoreActionCoordinator(
        context.contentResolver,
        MediaActionReducer.start(action, count.toLong()),
        requestFactory = { _, uris ->
            asked += uris
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        },
        ioDispatcher = Dispatchers.Unconfined,
        moveGuard = { _, _ -> },
    )

    private fun targets(vararg keys: MediaKey) = keys.map { MediaActionTarget(it, MediaKind.Image) }

    private val ordinary = listOf(MediaAction.Trash(true), MediaAction.Delete, MediaAction.Write, MediaAction.Favorite(true))
    private val move = MediaAction.MoveDelete("00000000-0000-0000-0000-000000000001")

    @Test fun oneForeignItemAmongTheOnesOfTheDeviceAsksAndroidNothing() {
        for (action in ordinary) for (key in foreign) {
            val coordinator = coordinator(action, 3)
            assertThrows("$action $key", IllegalArgumentException::class.java) { coordinator.stageChunk(targets(photo, key, onCard)) }
            // Trying again, or coming back after Android closed the app, is refused too.
            assertThrows("$action $key", IllegalArgumentException::class.java) { coordinator.retryCurrent() }
        }
        assertTrue(asked.isEmpty())
    }

    @Test fun aMoveDoesNotDeleteAForeignItem() {
        for (key in foreign) {
            assertThrows("$key", IllegalArgumentException::class.java) {
                runBlocking { coordinator(move, 1).stageVerifiedMove(targets(key)) }
            }
        }
        assertTrue(asked.isEmpty())
    }

    @Test fun theItemsOfTheDeviceAreAskedAbout() {
        ordinary.forEach { coordinator(it, 2).stageChunk(targets(photo, onCard)) }
        runBlocking { coordinator(move, 1).stageVerifiedMove(targets(photo)) }
        assertEquals(listOf(2, 2, 2, 2, 1), asked.map { it.size })
        assertEquals(
            listOf("content://media/external_primary/images/media/1", "content://media/1234-abcd/images/media/2"),
            asked.first().map { it.toString() },
        )
    }
}
