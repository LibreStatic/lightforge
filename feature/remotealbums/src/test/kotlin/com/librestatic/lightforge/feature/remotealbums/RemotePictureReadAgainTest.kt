package com.librestatic.lightforge.feature.remotealbums

import android.graphics.Bitmap
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.snapshots.Snapshot
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading a folder again hands each tile an equal but new photo while its picture is still on the way. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemotePictureReadAgainTest {
    private class NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private class SlowPictures : RemotePictures {
        val answer = CompletableDeferred<Boolean>()

        override fun cached(ref: RemoteMediaRef): Bitmap? = null

        override suspend fun load(ref: RemoteMediaRef, show: (Bitmap) -> Unit) = answer.await()

        override fun durationMillis(ref: RemoteMediaRef) = 0L

        override suspend fun cover(connectionId: String, path: RemotePath, mayRead: Boolean, link: Boolean): RemoteMediaRef? = null
    }

    private fun photo() = RemoteMediaRef("server", RemotePath(listOf("photos", "a.jpg")), 10, 20, MediaKind.Image)

    private fun TestScope.settle(clock: BroadcastFrameClock) {
        repeat(5) {
            Snapshot.sendApplyNotifications()
            advanceUntilIdle()
            clock.sendFrame(it.toLong())
            advanceUntilIdle()
        }
    }

    /** As a tile of the grid: the photo is its parameter, which is what the compiler compares by instance. */
    @Composable
    private fun Tile(ref: RemoteMediaRef, pictures: RemotePictures, shown: (RemotePictureState) -> Unit) {
        shown(rememberRemotePicture(ref, pictures, null))
    }

    @Test
    fun whatArrivesAfterTheFolderWasReadAgainReachesTheTile() = runTest {
        val clock = BroadcastFrameClock()
        val context: CoroutineContext = StandardTestDispatcher(testScheduler) + clock
        val recomposer = Recomposer(context)
        val running = launch(context) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes(), recomposer)
        val pictures = SlowPictures()
        val ref = mutableStateOf(photo(), neverEqualPolicy())
        var shown: RemotePictureState? = null

        composition.setContent { Tile(ref.value, pictures) { shown = it } }
        settle(clock)
        ref.value = photo()
        settle(clock)
        pictures.answer.complete(false)
        settle(clock)

        assertEquals(photo(), shown?.ref)
        assertTrue("the tile never learned how its picture ended", shown!!.missing)
        composition.dispose()
        recomposer.cancel()
        running.join()
    }
}
