package com.librestatic.lightforge.feature.videoeditor

import android.content.Context
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class PreviewMusicFocusTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val sound = shadowOf(context.getSystemService(AudioManager::class.java))
    private var lost = 0
    private val focus = PreviewMusicFocus(context) { lost++ }

    @Test
    fun itStopsWhenAnotherPlayerStarts() {
        assertTrue(focus.take())
        val request = sound.lastAudioFocusRequest
        assertEquals(AudioManager.AUDIOFOCUS_GAIN, request.audioFocusRequest.focusGain)

        request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, lost)
        request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, lost)
    }

    @Test
    fun itDoesNotSoundOverACall() {
        sound.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        assertFalse(focus.take())
    }

    @Test
    fun itGivesTheSoundBack() {
        focus.take()
        val asked = sound.lastAudioFocusRequest.audioFocusRequest

        focus.leave()

        assertNotNull(asked)
        assertSame(asked, sound.lastAbandonedAudioFocusRequest)
    }
}
