package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real key presses through the system: they reach the TV and leave the phone's own volume alone. */
@RunWith(AndroidJUnit4::class)
class CastMediaSessionDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val state = MutableStateFlow<CastUiState>(CastUiState.Idle)
    private val deltas = CopyOnWriteArrayList<Int>()
    private lateinit var session: CastMediaSession

    private val commands = object : CastCommands {
        override fun adjustVolume(deltaPercent: Int) { deltas += deltaPercent }
        override fun setVolume(percent: Int) = Unit
        override fun togglePlayPause() = Unit
        override fun next() = Unit
        override fun previous() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun stop() = Unit
    }

    @Before fun open() = instrumentation.runOnMainSync { session = CastMediaSession(context, state, scope, commands) }

    @After fun close() = instrumentation.runOnMainSync { scope.cancel(); session.close() }

    @Test fun volumeKeysReachThePlayingTvFromAnotherApp() {
        // Older versions ask for a MediaRouter route first; see CastMediaSession.
        assumeTrue(Build.VERSION.SDK_INT >= 36)
        state.value = casting(playing = true)
        Thread.sleep(800)
        pressBothAndCheck()
    }

    @Test fun volumeKeysReachAPausedTvFromTheScreen() = withActivity {
        state.value = casting(playing = false)
        Thread.sleep(800)
        pressBothAndCheck()
    }

    @Test fun volumeKeysReachAPausedTvFromTheOpenSheet() = withActivity { activity ->
        state.value = casting(playing = false)
        instrumentation.runOnMainSync { activity.showSheet(state.value) }
        Thread.sleep(1_500)
        // Only the sheet's own window may be the one that answers.
        instrumentation.runOnMainSync { activity.window.mediaController = null }
        pressBothAndCheck()
    }

    private fun pressBothAndCheck() {
        val phone = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        press("KEYCODE_VOLUME_UP")
        press("KEYCODE_VOLUME_DOWN")
        assertEquals(listOf(2, -2), deltas.toList())
        assertEquals(phone, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    private fun withActivity(block: (CastKeysTestActivity) -> Unit) {
        CastController.mediaSession.value = session.token
        val activity = instrumentation.startActivitySync(
            Intent(context, CastKeysTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as CastKeysTestActivity
        try {
            block(activity)
        } finally {
            CastController.mediaSession.value = null
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun press(key: String) {
        instrumentation.uiAutomation.executeShellCommand("input keyevent $key").close()
        Thread.sleep(1_500)
    }

    private fun casting(playing: Boolean) = CastUiState.Casting(
        deviceName = "TV", title = "clip.mp4", kind = CastKind.Video, preparing = false, playing = playing,
        positionMs = 0, durationMs = 60_000, volume = 30, index = 0, count = 1, slideshow = false,
    )
}
