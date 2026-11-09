package com.librestatic.lightforge.feature.viewer.shared

import androidx.media3.common.text.Cue
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSubtitleOverlayTest {
    @Test fun `only non blank text cues become lines`() {
        val cues = listOf(
            Cue.Builder().setText("Hello").build(),
            Cue.Builder().setText("  ").build(),
            Cue.Builder().setText(" World \n").build(),
        )
        assertEquals(listOf("Hello", "World"), subtitleLines(cues))
        assertEquals(emptyList<String>(), subtitleLines(emptyList()))
    }
}
