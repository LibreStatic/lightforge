package com.librestatic.lightforge.feature.viewer

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.librestatic.lightforge.feature.audioplayer.AudioPlayerStatus
import com.librestatic.lightforge.feature.audioplayer.AudioQueue
import com.librestatic.lightforge.feature.audioplayer.AudioTrack
import com.librestatic.lightforge.feature.audioplayer.PlayingSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the queue, the bar and the service see. Nothing is decoded here: that something is heard needs a device. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class QueuePlayerTest {
    private var fake = FakePlayer()
    private var started = 0
    private var stopped = 0
    private var made = 0
    private val skipped = mutableListOf<String>()
    private val player = QueuePlayer(
        newPlayer = { if (made++ > 0) fake = FakePlayer(); fake },
        onSkipped = { skipped += it.id },
        startService = { started++ },
        stopService = {
            assertFalse("the session lets go before the player is released", fake.released)
            stopped++
        },
        scope = CoroutineScope(StandardTestDispatcher()),
    )
    private val tracks = listOf("a", "b", "c").map { AudioTrack(it, "content://music/$it", it.uppercase()) }

    @After fun close() = player.close()

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun play(index: Int = 0) {
        player.play(AudioQueue(tracks, index))
        settle()
    }

    private val state get() = player.state.value

    @Test
    fun theWholeQueueIsHandedOverAndStartsAtTheFileThatWasTapped() {
        play(1)

        assertEquals(3, fake.mediaItemCount)
        assertEquals("b", state!!.track.id)
        assertEquals(AudioPlayerStatus.Playing, state!!.status)
        assertEquals(1, started)
    }

    @Test
    fun aMoveFromTheNotificationReachesTheBar() {
        play()

        fake.seekToNextMediaItem()
        settle()

        assertEquals("b", state!!.track.id)
    }

    @Test
    fun theEndOfTheQueueWaitsAndPlaysTheLastFileAgain() {
        play(2)
        fake.change { setPlaybackState(Player.STATE_ENDED) }
        settle()
        assertEquals(AudioPlayerStatus.Ended, state!!.status)

        player.togglePlayback()
        settle()

        assertEquals("c", state!!.track.id)
        assertTrue(fake.playWhenReady)
        // The service stopped by itself at the end.
        assertEquals(2, started)
    }

    private fun fail() {
        fake.change {
            setPlaybackState(Player.STATE_IDLE)
                .setPlayerError(PlaybackException("broken", null, PlaybackException.ERROR_CODE_DECODING_FAILED))
        }
        settle()
    }

    @Test
    fun aFileThatCannotBePlayedIsSkippedAndSaidSo() {
        play()

        fail()

        assertEquals("b", state!!.track.id)
        assertEquals(AudioPlayerStatus.Playing, state!!.status)
        assertEquals(listOf("a"), skipped)
    }

    @Test
    fun whenNothingLeftCanBePlayedItStops() {
        play()

        repeat(3) { fail() }

        assertEquals("c", state!!.track.id)
        assertEquals(AudioPlayerStatus.Failed, state!!.status)
        assertEquals(listOf("a", "b"), skipped)
    }

    @Test
    fun aBadFileMetGoingBackIsSkippedBackwards() {
        play(2)
        player.previous()
        settle()
        assertEquals("b", state!!.track.id)

        fail()

        assertEquals("a", state!!.track.id)
        assertEquals(listOf("b"), skipped)
    }

    @Test
    fun deletedFilesLeaveTheQueueAndTheLastOneClosesIt() {
        play(1)

        player.remove(setOf("a"))
        settle()
        assertEquals("b", state!!.track.id)
        assertEquals(2, fake.mediaItemCount)

        player.remove(setOf("b", "c"))
        assertNull(state)
        assertTrue(fake.released)
        assertEquals(1, stopped)
    }

    @Test
    fun aVideoThatIsHeardPausesTheAudioAndTheOtherWayRound() {
        var videoPlays = true
        val video = Any()
        play()

        PlayingSound.videoStarted(video) { videoPlays = false; PlayingSound.videoStopped(video) }
        settle()
        assertFalse(fake.playWhenReady)
        assertEquals(AudioPlayerStatus.Paused, state!!.status)
        assertTrue(videoPlays)

        // As the button of the notification does, without going through the bar.
        fake.play()
        settle()
        assertTrue(fake.playWhenReady)
        assertFalse(videoPlays)
    }

    @Test
    fun aClosedPlayerNoLongerAnswersToVideos() {
        play()
        player.close()

        PlayingSound.videoStarted(this) {}
        PlayingSound.videoStopped(this)

        assertNull(player.state.value)
        player.play(AudioQueue(tracks, 0))
        assertEquals(2, made)
    }

    private class FakePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        var released = false
        private var now = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .build()

        fun change(what: State.Builder.() -> State.Builder) {
            now = now.buildUpon().what().build()
            invalidateState()
        }

        private fun done(what: State.Builder.() -> State.Builder): ListenableFuture<*> {
            now = now.buildUpon().what().build()
            return Futures.immediateVoidFuture()
        }

        override fun getState() = now

        override fun handleSetMediaItems(mediaItems: MutableList<androidx.media3.common.MediaItem>, startIndex: Int, startPositionMs: Long) =
            done {
                setPlaylist(mediaItems.map { MediaItemData.Builder(it.mediaId).setMediaItem(it).build() })
                    .setCurrentMediaItemIndex(startIndex)
            }

        override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
            val left = now.playlist.filterIndexed { index, _ -> index !in fromIndex until toIndex }
            val at = now.currentMediaItemIndex
            return done { setPlaylist(left).setCurrentMediaItemIndex(if (at >= toIndex) at - (toIndex - fromIndex) else at) }
        }

        override fun handlePrepare() = done { setPlaybackState(Player.STATE_READY).setPlayerError(null) }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) =
            done { setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
            setCurrentMediaItemIndex(mediaItemIndex).also { if (now.playbackState == Player.STATE_ENDED) it.setPlaybackState(Player.STATE_READY) }
        }

        override fun handleRelease(): ListenableFuture<*> {
            released = true
            return Futures.immediateVoidFuture()
        }
    }
}
