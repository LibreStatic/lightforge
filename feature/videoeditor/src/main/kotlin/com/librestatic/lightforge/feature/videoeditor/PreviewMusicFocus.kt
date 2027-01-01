package com.librestatic.lightforge.feature.videoeditor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * The turn of the music of a preview. Android gives the sound of the device to one player at a time, also among the
 * players of one app, so asking for it stops the audio player of the app and the music of any other. The videos of the
 * app never ask for it: with those, PlayingSound in the audio player keeps the turns.
 */
internal class PreviewMusicFocus(context: Context, onLost: () -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)

    val attributes: AudioAttributes =
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private val request =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                // Android lowers the volume by itself for a short sound of another app.
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onLost()
            }
            .build()

    /** False while something else may not be interrupted, such as a call. */
    fun take(): Boolean = manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    fun leave() {
        manager.abandonAudioFocusRequest(request)
    }
}
