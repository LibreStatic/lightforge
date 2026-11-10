package com.librestatic.lightforge.feature.viewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundAudioPolicyTest {
    private fun decide(
        enabled: Boolean = true,
        video: Boolean = true,
        playing: Boolean = true,
        pip: Boolean = false,
        private: Boolean = false,
    ) = shouldHandOverToBackgroundAudio(enabled, video, playing, pip, private)

    @Test fun handsOverAPlayingVideoWhenEnabled() = assertTrue(decide())
    @Test fun staysPausedWhenSettingIsOff() = assertFalse(decide(enabled = false))
    @Test fun ignoresPausedVideos() = assertFalse(decide(playing = false))
    @Test fun ignoresPhotos() = assertFalse(decide(video = false))
    @Test fun pictureInPictureKeepsPlayingByItself() = assertFalse(decide(pip = true))
    @Test fun neverForPrivateMedia() = assertFalse(decide(private = true))
}
